package lila.report

import scala.concurrent.duration._

import com.softwaremill.macwire._
import org.joda.time.DateTime
import reactivemongo.api.ReadPreference

import lila.db.dsl._
import lila.memo.CacheApi._
import lila.user.User
import lila.user.UserRepo

final class ReportApi(
    val coll: Coll,
    userRepo: UserRepo,
    autoAnalysis: AutoAnalysis,
    securityApi: lila.security.SecurityApi,
    userSpyApi: lila.security.UserSpyApi,
    playbanApi: lila.playban.PlaybanApi,
    isOnline: lila.socket.IsOnline,
    cacheApi: lila.memo.CacheApi,
    thresholds: Thresholds,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    system: akka.actor.ActorSystem,
) {

  import BSONHandlers._
  import Report.Candidate

  private lazy val accuracyOf = accuracy.of _

  private lazy val scorer = wire[ReportScore]

  def create(data: ReportSetup, reporter: Reporter): Funit =
    Reason(data.reason) ?? { reason =>
      getSuspect(data.user.id) flatMap {
        _ ?? { suspect =>
          create(
            Report.Candidate(
              reporter,
              suspect,
              reason,
              data.text,
            ),
          )
        }
      }
    }

  def create(c: Candidate, score: Report.Score => Report.Score = identity): Funit =
    (!c.reporter.user.marks.reportban && !isAlreadySlain(c)) ?? {
      scorer(c) map (_ withScore score) flatMap { case scored @ Candidate.Scored(candidate, _) =>
        coll
          .one[Report](
            $doc(
              "user"   -> candidate.suspect.user.id,
              "reason" -> candidate.reason,
              "open"   -> true,
            ),
          )
          .flatMap { prev =>
            val report = Report.make(scored, prev)
            lila.mon.mod.report.create(report.reason.key).increment()
            coll.update.one($id(report.id), report, upsert = true).void >>
              autoAnalysis(candidate)
          } >>-
          nbOpenCache.invalidateUnit()
      }
    }

  def commFlag(reporter: Reporter, suspect: Suspect, resource: String, text: String) =
    create(
      Candidate(
        reporter,
        suspect,
        Reason.Comm,
        s"${Reason.Comm.flagText} $resource ${text take 140}",
      ),
    )

  def autoCommFlag(suspectId: SuspectId, resource: String, text: String) =
    getLishogiReporter flatMap { reporter =>
      getSuspect(suspectId.value) flatMap {
        _ ?? { suspect =>
          create(
            Candidate(
              reporter,
              suspect,
              Reason.Comm,
              s"${Reason.Comm.flagText} $resource ${text take 140}",
            ),
          )
        }
      }
    }

  private def isAlreadySlain(candidate: Candidate) =
    (candidate.isCheat && candidate.suspect.user.marks.engine) ||
      (candidate.isAutomatic && candidate.isOther && candidate.suspect.user.marks.troll) ||
      (candidate.isComm && candidate.suspect.user.marks.troll)

  def getLishogiMod: Fu[Mod] = userRepo.lishogi dmap2 Mod.apply orFail "User lishogi is missing"
  def getLishogiReporter: Fu[Reporter] =
    getLishogiMod map { l =>
      Reporter(l.user)
    }

  def getSuspect(username: String): Fu[Option[Suspect]] =
    userRepo named username dmap2 Suspect.apply

  def autoCheatPrintReport(userId: String): Funit =
    coll.exists(
      $doc(
        "user"   -> userId,
        "reason" -> Reason.CheatPrint.key,
      ),
    ) flatMap {
      case true => funit // only report once
      case _ =>
        getSuspect(userId) zip getLishogiReporter flatMap {
          case (Some(suspect), reporter) =>
            create(
              Candidate(
                reporter = reporter,
                suspect = suspect,
                reason = Reason.CheatPrint,
                text = "Shares print with known cheaters",
              ),
            )
          case _ => funit
        }
    }

  def autoCheatReport(userId: String, text: String): Funit =
    getSuspect(userId) zip
      getLishogiReporter zip
      findRecent(1, selectRecent(SuspectId(userId), Reason.Cheat))
        .map(_.flatMap(_.atoms.toList)) flatMap {
        case ((Some(suspect), reporter), atoms) if atoms.forall(_.byHuman) =>
          lila.mon.cheat.autoReport.increment()
          create(
            Candidate(
              reporter = reporter,
              suspect = suspect,
              reason = Reason.Cheat,
              text = text,
            ),
          )
        case _ => funit
      }

  def autoBotReport(userId: String, referer: Option[String], name: String): Funit =
    getSuspect(userId) zip getLishogiReporter flatMap {
      case (Some(suspect), reporter) =>
        create(
          Candidate(
            reporter = reporter,
            suspect = suspect,
            reason = Reason.Cheat,
            text = s"""$name bot detected on ${referer | "?"}""",
          ),
        )
      case _ => funit
    }

  def maybeAutoPlaybanReport(userId: String): Funit =
    userSpyApi.getUserIdsWithSameIpAndPrint(userId) flatMap { ids =>
      playbanApi.bans(ids.toList ::: List(userId)) flatMap { bans =>
        (bans.values.sum >= 80) ?? {
          userRepo.byId(userId) zip
            getLishogiReporter zip
            findRecent(1, selectRecent(SuspectId(userId), Reason.Playbans)) flatMap {
              case ((Some(abuser), reporter), past) if past.sizeIs < 1 =>
                create(
                  Candidate(
                    reporter = reporter,
                    suspect = Suspect(abuser),
                    reason = Reason.Playbans,
                    text =
                      s"${bans.values.sum} playbans over ${bans.keys.size} accounts with IP+Print match.",
                  ),
                )
              case _ => funit
            }
        }
      }
    }

  def processAndGetBySuspect(suspect: Suspect): Fu[List[Report]] =
    for {
      all <- recent(suspect, 10)
      open = all.filter(_.open)
      _ <- doProcessReport($inIds(open.map(_.id)), ModId.lishogi)
    } yield {
      nbOpenCache.invalidateUnit()
      open
    }

  def reopenReports(suspect: Suspect): Funit =
    for {
      all <- recent(suspect, 10)
      closed = all.filter { r =>
        r.processedBy.has(ModId.lishogi.value) && !closedByMark(r, suspect.user)
      }
      _ <-
        coll.update
          .one(
            $inIds(closed.map(_.id)),
            $set("open" -> true) ++ $unset("processedBy"),
            multi = true,
          )
          .void
    } yield nbOpenCache.invalidateUnit()

  // the rooms that lishogi's own marks close (ModApi.autoMark, garbageCollect, GCImmediateSb)
  private def closedByMark(report: Report, user: User) =
    report.room match {
      case Room.Cheat | Room.Print => user.marks.engine || user.marks.alt
      case Room.Comm               => user.marks.troll || user.marks.alt
      case _                       => false
    }

  def autoBoostReport(
      winnerId: User.ID,
      loserId: User.ID,
      isExempt: User.ID => Fu[Boolean],
  ): Funit =
    securityApi.shareIpOrPrint(winnerId, loserId) zip
      userRepo.byId(winnerId) zip userRepo.byId(loserId) zip getLishogiReporter flatMap {
        case (((isSame, Some(winner)), Some(loser)), reporter) if !winner.lame && !loser.lame =>
          val suspect = if (isSame) winner else loser
          isExempt(suspect.id) flatMap { exempt =>
            !exempt ?? create(
              Candidate(
                reporter = reporter,
                suspect = Suspect(suspect),
                reason = Reason.Boost,
                text = if (isSame) s"Farms rating points from @${loser.username} (same IP or print)"
                else
                  s"Sandbagging - the winning player @${winner.username} has different IPs & prints",
              ),
            )
          }
        case _ => funit
      }

  def byId(id: Report.ID) = coll.byId[Report](id)

  def process(mod: Mod, reportId: Report.ID): Funit =
    for {
      report <- byId(reportId) orFail s"no such report $reportId"
      _ <-
        if (report.open)
          getSuspect(report.user) orFail s"No such suspect $report" flatMap {
            process(mod, _, Set(Room(report.reason)), reportId.some)
          }
        else inquiries.release(mod, report)
    } yield ()

  def process(mod: Mod, sus: Suspect, rooms: Set[Room], reportId: Option[Report.ID] = None): Funit =
    inquiries
      .ofModId(mod.user.id)
      .dmap(_.filter(_.user == sus.user.id))
      .flatMap { inquiry =>
        val relatedSelector = $doc(
          "user" -> sus.user.id,
          "room" $in rooms,
          "open" -> true,
        )
        val reportSelector = reportId.orElse(inquiry.map(_.id)).fold(relatedSelector) { id =>
          $or($id(id), relatedSelector)
        }
        accuracy.invalidate(reportSelector) >>
          doProcessReport(reportSelector, mod.id).void >>-
          nbOpenCache.invalidateUnit() >>-
          lila.mon.mod.report.close.increment().unit
      }

  private def doProcessReport(selector: Bdoc, by: ModId): Funit =
    coll.update
      .one(
        selector,
        $set(
          "open"        -> false,
          "processedBy" -> by.value,
        ) ++ $unset("inquiry"),
        multi = true,
      )
      .void

  def autoInsultReport(userId: String, text: String, major: Boolean): Funit =
    getSuspect(userId) zip getLishogiReporter flatMap {
      case (Some(suspect), reporter) =>
        create(
          Candidate(
            reporter = reporter,
            suspect = suspect,
            reason = Reason.Comm,
            text = text,
          ),
          score => if (major) Report.Score(score.value atLeast thresholds.score()) else score,
        )
      case _ => funit
    }

  def moveToXfiles(id: String): Funit =
    coll.update
      .one(
        $id(id),
        $set("room" -> Room.Xfiles.key) ++ $unset("inquiry"),
      )
      .void >>- nbOpenCache.invalidateUnit()

  private val closedSelect: Bdoc   = $doc("open" -> false)
  private def scoreThresholdSelect = $doc("score" $gte thresholds.score())
  private val sortLastAtomAt       = $doc("atoms.0.at" -> -1)

  private def roomSelect(room: Option[Room]): Bdoc =
    room.fold($doc("room" $ne Room.Xfiles.key)) { r =>
      $doc("room" -> r)
    }

  // by reason, as comm reports keep it when moved to the X-files
  private def commSelect(canSeeComm: Boolean): Bdoc =
    !canSeeComm ?? $doc("reason" $ne Reason.Comm.key)

  private def selectOpenInRoom(room: Option[Room], canSeeComm: Boolean) =
    $doc("open" -> true) ++ roomSelect(room) ++ commSelect(canSeeComm) ++ scoreThresholdSelect

  private def selectOpenAvailableInRoom(room: Option[Room], canSeeComm: Boolean) =
    selectOpenInRoom(room, canSeeComm) ++ $doc("inquiry" $exists false)

  // all, and without comm reports
  private val nbOpenCache = cacheApi.unit[(Int, Int)] {
    _.refreshAfterWrite(5 minutes)
      .buildAsyncFuture { _ =>
        coll
          .countSel(selectOpenAvailableInRoom(none, canSeeComm = true))
          .addEffect(lila.mon.mod.report.unprocessed.update(_).unit) zip
          coll.countSel(selectOpenAvailableInRoom(none, canSeeComm = false))
      }
  }

  def nbOpen(canSeeComm: Boolean): Fu[Int] =
    nbOpenCache.getUnit.dmap { case (all, withoutComm) => if (canSeeComm) all else withoutComm }

  def recent(
      suspect: Suspect,
      nb: Int,
      readPreference: ReadPreference = ReadPreference.secondaryPreferred,
  ): Fu[List[Report]] =
    coll
      .find($doc("user" -> suspect.id.value))
      .sort(sortLastAtomAt)
      .cursor[Report](readPreference)
      .list(nb)

  def moreLike(report: Report, nb: Int): Fu[List[Report]] =
    coll
      .find($doc("user" -> report.user, "_id" $ne report.id))
      .sort(sortLastAtomAt)
      .cursor[Report]()
      .list(nb)

  def byAndAbout(user: User, nb: Int): Fu[Report.ByAndAbout] =
    for {
      by <-
        coll
          .find(
            $doc("atoms.by" -> user.id),
          )
          .sort(sortLastAtomAt)
          .cursor[Report](ReadPreference.secondaryPreferred)
          .list(nb)
      about <- recent(Suspect(user), nb, ReadPreference.secondaryPreferred)
    } yield Report.ByAndAbout(by, about)

  def currentCheatReport(suspect: Suspect): Fu[Option[Report]] =
    coll.one[Report](
      $doc(
        "user" -> suspect.user.id,
        "room" -> Room.Cheat.key,
        "open" -> true,
      ),
    )

  def recentReportersOf(sus: Suspect): Fu[List[ReporterId]] =
    coll.distinctEasy[ReporterId, List](
      "atoms.by",
      $doc(
        "user" -> sus.user.id,
        "atoms.0.at" $gt DateTime.now.minusDays(6),
      ),
      ReadPreference.secondaryPreferred,
    ) dmap (_ filterNot ReporterId.lishogi.==)

  def openAndRecentWithFilter(
      nb: Int,
      room: Option[Room],
      canSeeComm: Boolean,
  ): Fu[List[Report.WithSuspect]] =
    for {
      opens <- findBest(nb, selectOpenInRoom(room, canSeeComm))
      nbClosed = nb - opens.size
      closed <-
        if (room.has(Room.Xfiles) || nbClosed < 1) fuccess(Nil)
        else findRecent(nbClosed, closedSelect ++ roomSelect(room) ++ commSelect(canSeeComm))
      withNotes <- addSuspectsAndNotes(opens ++ closed)
    } yield withNotes

  private def findNext(room: Room, canSeeComm: Boolean): Fu[Option[Report]] =
    findBest(1, selectOpenAvailableInRoom(room.some, canSeeComm)).map(_.headOption)

  private def addSuspectsAndNotes(reports: List[Report]): Fu[List[Report.WithSuspect]] =
    userRepo byIdsSecondary (reports.map(_.user).distinct) map { users =>
      reports
        .flatMap { r =>
          users.find(_.id == r.user) map { u =>
            Report.WithSuspect(r, Suspect(u), isOnline(u.id))
          }
        }
        .sortBy(-_.urgency)
    }

  object accuracy {

    private val cache =
      cacheApi[User.ID, Option[Accuracy]](512, "report.accuracy") {
        _.expireAfterWrite(24 hours)
          .buildAsyncFuture { reporterId =>
            coll
              .find(
                $doc(
                  "atoms.by" -> reporterId,
                  "room"     -> Room.Cheat.key,
                  "open"     -> false,
                ),
              )
              .sort(sortLastAtomAt)
              .cursor[Report](ReadPreference.secondaryPreferred)
              .list(20) flatMap { reports =>
              if (reports.sizeIs < 4) fuccess(none) // not enough data to know
              else {
                val userIds = reports.map(_.user).distinct
                userRepo countEngines userIds map { nbEngines =>
                  Accuracy {
                    Math.round((nbEngines + 0.5f) / (userIds.length + 2f) * 100)
                  }.some
                }
              }
            }
          }
      }

    def of(reporter: ReporterId): Fu[Option[Accuracy]] =
      cache get reporter.value

    def apply(candidate: Candidate): Fu[Option[Accuracy]] =
      (candidate.reason == Reason.Cheat) ?? of(candidate.reporter.id)

    def invalidate(selector: Bdoc): Funit =
      coll
        .distinctEasy[User.ID, List]("atoms.by", selector, ReadPreference.secondaryPreferred)
        .map {
          _ foreach cache.invalidate
        }
        .void
  }

  def countOpenByRooms(canSeeComm: Boolean): Fu[Room.Counts] =
    coll
      .aggregateList(maxDocs = 100) { framework =>
        import framework._
        Match(selectOpenAvailableInRoom(none, canSeeComm)) -> List(
          GroupField("room")("nb" -> SumAll),
        )
      }
      .map { docs =>
        Room.Counts(docs.flatMap { doc =>
          doc.string("_id") flatMap Room.apply flatMap { room =>
            doc.int("nb") map { room -> _ }
          }
        }.toMap)
      }

  private def findRecent(nb: Int, selector: Bdoc): Fu[List[Report]] =
    (nb > 0) ?? {
      coll.find(selector).sort(sortLastAtomAt).cursor[Report]().list(nb)
    }

  private def findBest(nb: Int, selector: Bdoc): Fu[List[Report]] =
    (nb > 0) ?? {
      coll.find(selector).sort($sort desc "score").cursor[Report]().list(nb)
    }

  private def selectRecent(suspect: SuspectId, reason: Reason): Bdoc =
    $doc(
      "atoms.0.at" $gt DateTime.now.minusDays(7),
      "user"   -> suspect.value,
      "reason" -> reason,
    )

  object inquiries {

    private val workQueue =
      new lila.hub.DuctSequencer(
        maxSize = 32,
        timeout = 20 seconds,
        name = "report.inquiries",
      )

    def allBySuspect: Fu[Map[User.ID, Report.Inquiry]] =
      coll.list[Report]($doc("inquiry.mod" $exists true)) map {
        _.view
          .flatMap { r =>
            r.inquiry map { i =>
              r.user -> i
            }
          }
          .toMap
      }

    def ofModId(modId: User.ID): Fu[Option[Report]] = coll.one[Report]($doc("inquiry.mod" -> modId))

    def ofSuspectId(suspectId: User.ID): Fu[Option[Report.Inquiry]] =
      coll.primitiveOne[Report.Inquiry](
        $doc("inquiry.mod" $exists true, "user" -> suspectId),
        "inquiry",
      )

    /*
     * If the mod has no current inquiry, just start this one.
     * If they had another inquiry, cancel it and start this one instead.
     * If they already are on this inquiry, cancel it.
     * A closed report stays closed, unless reopen is set.
     */
    def toggle(mod: Mod, id: Report.ID, reopen: Boolean = false): Fu[Option[Report]] =
      workQueue {
        doToggle(mod, id, reopen)
      }

    private def doToggle(mod: Mod, id: Report.ID, reopen: Boolean): Fu[Option[Report]] =
      for {
        report <- coll.byId[Report](id) orElse coll.one[Report](
          $doc("user" -> id, "inquiry.mod" $exists true),
        ) orFail s"No report $id found"
        current <- ofModId(mod.user.id)
        _       <- current ?? cancel(mod)
        _ <-
          report.inquiry.isEmpty ?? {
            val inquiry = $doc("inquiry" -> Report.Inquiry(mod.user.id, DateTime.now))
            coll.update
              .one(
                $id(report.id),
                if (reopen) $set(inquiry ++ $doc("open" -> true)) ++ $unset("processedBy")
                else $set(inquiry),
              )
              .void
          }
      } yield {
        nbOpenCache.invalidateUnit()
        report.inquiry.isEmpty option report
      }

    def toggleNext(mod: Mod, room: Room, canSeeComm: Boolean): Fu[Option[Report]] =
      workQueue {
        findNext(room, canSeeComm) flatMap {
          _ ?? { report =>
            doToggle(mod, report.id, reopen = false)
          }
        }
      }

    private[report] def release(mod: Mod, report: Report): Funit =
      report.inquiry.exists(_.mod == mod.user.id) ?? {
        coll.unsetField($id(report.id), "inquiry").void
      }

    private def cancel(mod: Mod)(report: Report): Funit =
      if (report.open && report.isOther && report.onlyAtom.map(_.by.value).has(mod.user.id))
        coll.delete.one($id(report.id)).void // cancel spontaneous inquiry
      else
        coll.unsetField($id(report.id), "inquiry").void

    def spontaneous(mod: Mod, sus: Suspect): Fu[Report] =
      openOther(mod, sus, Report.spontaneousText)

    def appeal(mod: Mod, sus: Suspect): Fu[Report] =
      openOther(mod, sus, Report.appealText)

    private def openOther(mod: Mod, sus: Suspect, name: String): Fu[Report] =
      ofModId(mod.user.id) flatMap { current =>
        current.??(cancel(mod)) >> {
          val report = Report
            .make(
              Candidate(
                Reporter(mod.user),
                sus,
                Reason.Other,
                name,
              ) scored Report.Score(0),
              none,
            )
            .copy(inquiry = Report.Inquiry(mod.user.id, DateTime.now).some)
          coll.insert.one(report) >>- nbOpenCache.invalidateUnit() inject report
        }
      }

    private[report] def expire: Funit =
      workQueue {
        val selector = $doc(
          "inquiry.mod" $exists true,
          "inquiry.seenAt" $lt DateTime.now.minusMinutes(20),
        )
        coll.delete.one(
          selector ++ $doc(
            "open"   -> true,
            "reason" -> Reason.Other.key,
            "atoms"  -> $doc("$size" -> 1),
            "atoms.0.text" $in List(Report.spontaneousText, Report.appealText),
            "$expr" -> $doc(
              "$eq" -> $arr($doc("$arrayElemAt" -> $arr("$atoms.by", 0)), "$inquiry.mod"),
            ),
          ),
        ) >>
          coll.update.one(selector, $unset("inquiry"), multi = true).void >>-
          nbOpenCache.invalidateUnit()
      }
  }
}
