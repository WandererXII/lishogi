package lila.mod

import org.joda.time.DateTime
import reactivemongo.api.bson.BSONDocumentHandler

import lila.db.dsl._
import lila.report.Mod
import lila.report.ModId
import lila.report.Report
import lila.report.Suspect
import lila.security.Permission
import lila.user.User

final class ModlogApi(repo: ModlogRepo)(implicit
    ec: scala.concurrent.ExecutionContext,
) {

  private def coll = repo.coll

  implicit private val ModlogBSONHandler: BSONDocumentHandler[Modlog] =
    reactivemongo.api.bson.Macros.handler[Modlog]

  def streamerDecline(mod: Mod, streamerId: User.ID) =
    add {
      Modlog(mod.user.id, streamerId.some, Modlog.streamerDecline)
    }
  def streamerList(mod: Mod, streamerId: User.ID, v: Boolean) =
    add {
      Modlog(mod.user.id, streamerId.some, if (v) Modlog.streamerList else Modlog.streamerUnlist)
    }
  def streamerTier(mod: Mod, streamerId: User.ID, v: Int) =
    add {
      Modlog(mod.user.id, streamerId.some, Modlog.streamerTier, v.toString.some)
    }

  def puzzleDelete(mod: Mod, puzzleId: String) =
    add {
      Modlog(mod.user.id, none, Modlog.puzzleDelete, details = s"#$puzzleId".some)
    }

  def puzzleReport(mod: Mod, puzzleId: String, close: Boolean) =
    add {
      Modlog(
        mod.user.id,
        none,
        if (close) Modlog.puzzleCloseReport else Modlog.puzzleReopenReport,
        details = s"/training/report/puzzle/$puzzleId".some,
      )
    }

  def alt(mod: Mod, sus: Suspect, v: Boolean) =
    add {
      Modlog.make(mod, sus, if (v) Modlog.alt else Modlog.unalt)
    }

  def engine(mod: Mod, sus: Suspect, v: Boolean) =
    add {
      Modlog.make(mod, sus, if (v) Modlog.engine else Modlog.unengine)
    }

  def booster(mod: Mod, sus: Suspect, v: Boolean) =
    add {
      Modlog.make(mod, sus, if (v) Modlog.booster else Modlog.unbooster)
    }

  def troll(mod: Mod, sus: Suspect) =
    add {
      Modlog.make(mod, sus, if (sus.user.marks.troll) Modlog.troll else Modlog.untroll)
    }

  def setKidMode(mod: User.ID, kid: User.ID) =
    add {
      Modlog(mod, kid.some, Modlog.setKidMode)
    }

  def deletePmsAndChats(mod: User.ID, user: User.ID, withForum: Boolean) =
    add {
      Modlog(
        mod,
        user.some,
        Modlog.deletePmsAndChats,
        details = withForum option "and forum posts",
      )
    }

  // at most once per hour for the same mod and user, so that page reloads don't flood the log
  def viewPrivateComms(mod: User.ID, user: User.ID): Funit =
    coll.exists(
      $doc(
        "mod"    -> mod,
        "user"   -> user,
        "action" -> Modlog.viewPrivateComms,
        "date" $gt DateTime.now.minusHours(1),
      ),
    ) flatMap { recently =>
      !recently ?? add {
        Modlog(mod, user.some, Modlog.viewPrivateComms)
      }
    }

  def disableTwoFactor(mod: User.ID, user: User.ID) =
    add {
      Modlog(mod, user.some, Modlog.disableTwoFactor)
    }

  def closeAccount(mod: User.ID, user: User.ID) =
    add {
      Modlog(mod, user.some, Modlog.closeAccount)
    }

  def selfCloseAccount(user: User.ID, openReports: List[Report]) =
    add {
      Modlog(
        ModId.lishogi.value,
        user.some,
        Modlog.selfCloseAccount,
        details =
          openReports.map(r => s"${r.reason.name} report").mkString(", ").some.filter(_.nonEmpty),
      )
    }

  // closed by a mod, and not reopened by one since
  def hasModClose(user: User.ID): Fu[Boolean] =
    coll.primitiveOne[String](
      $doc("user" -> user, "action" $in List(Modlog.closeAccount, Modlog.reopenAccount)),
      $sort desc "date",
      "action",
    ) dmap { _ has Modlog.closeAccount }

  def reopenAccount(mod: User.ID, user: User.ID, hasEmail: Boolean) =
    add {
      Modlog(
        mod,
        user.some,
        Modlog.reopenAccount,
        (!hasEmail) option "Previous email is now used by another account, reopened without email",
      )
    }

  def addTitle(mod: User.ID, user: User.ID, title: String) =
    add {
      Modlog(mod, user.some, Modlog.setTitle, title.some)
    }

  def removeTitle(mod: User.ID, user: User.ID) =
    add {
      Modlog(mod, user.some, Modlog.removeTitle)
    }

  def setEmail(mod: User.ID, user: User.ID) =
    add {
      Modlog(mod, user.some, Modlog.setEmail)
    }

  def deletePost(
      mod: User.ID,
      user: Option[User.ID],
      author: Option[User.ID],
      text: String,
  ) =
    add {
      Modlog(
        mod,
        user,
        Modlog.deletePost,
        details = Some(
          author.??(_ + " ") + text.take(400),
        ),
      )
    }

  def toggleCloseTopic(mod: User.ID, categ: String, topic: String, closed: Boolean) =
    add {
      Modlog(
        mod,
        none,
        if (closed) Modlog.closeTopic else Modlog.openTopic,
        details = s"$categ/$topic".some,
      )
    }

  def toggleHideTopic(mod: User.ID, categ: String, topic: String, hidden: Boolean) =
    add {
      Modlog(
        mod,
        none,
        if (hidden) Modlog.hideTopic else Modlog.showTopic,
        details = s"$categ/$topic".some,
      )
    }

  def toggleStickyTopic(mod: User.ID, categ: String, topic: String, sticky: Boolean) =
    add {
      Modlog(
        mod,
        none,
        if (sticky) Modlog.stickyTopic else Modlog.unstickyTopic,
        details = s"$categ/$topic".some,
      )
    }

  def deleteTeam(mod: User.ID, name: String, desc: String) =
    add {
      Modlog(mod, none, Modlog.deleteTeam, details = s"$name / $desc".take(200).some)
    }

  def disableTeam(mod: User.ID, name: String, desc: String) =
    add {
      Modlog(mod, none, Modlog.disableTeam, details = s"$name / $desc".take(200).some)
    }

  def terminateTournament(mod: User.ID, name: String) =
    add {
      Modlog(mod, none, Modlog.terminateTournament, details = name.some)
    }

  def chatTimeout(mod: User.ID, user: User.ID, reason: String, text: String) =
    add {
      Modlog(mod, user.some, Modlog.chatTimeout, details = s"$reason: $text".some)
    }

  def setPermissions(
      mod: Mod,
      user: User.ID,
      added: Set[Permission],
      removed: Set[Permission],
  ) =
    (added.nonEmpty || removed.nonEmpty) ?? add {
      val details = (added.toList.map(p => s"+${p.name}") ++ removed.toList.map(p => s"-${p.name}"))
        .mkString(", ")
      Modlog(mod.id.value, user.some, Modlog.permissions, details = details.some)
    }

  def lifetimePatron(mod: User.ID, user: User.ID, reason: String) =
    add {
      Modlog(mod, user.some, Modlog.lifetimePatron, details = reason.some)
    }

  def reportban(mod: Mod, sus: Suspect, v: Boolean) =
    add {
      Modlog.make(mod, sus, if (v) Modlog.reportban else Modlog.unreportban)
    }

  def modMessage(mod: User.ID, user: User.ID, subject: String) =
    add {
      Modlog(mod, user.some, Modlog.modMessage, details = subject.some)
    }

  def cheatDetected(user: User.ID, gameId: String) =
    add {
      Modlog("lishogi", user.some, Modlog.cheatDetected, details = s"game $gameId".some)
    }

  def cli(by: User.ID, command: String) =
    add {
      Modlog(by, none, Modlog.cli, command.some)
    }

  def garbageCollect(mod: Mod, sus: Suspect) =
    add {
      Modlog.make(mod, sus, Modlog.garbageCollect)
    }

  def rankban(mod: Mod, sus: Suspect, v: Boolean) =
    add {
      Modlog.make(mod, sus, if (v) Modlog.rankban else Modlog.unrankban)
    }

  def teamKick(mod: User.ID, user: User.ID, teamName: String) =
    add {
      Modlog(mod, user.some, Modlog.teamKick, details = Some(teamName take 140))
    }

  def teamEdit(mod: User.ID, teamOwner: User.ID, teamName: String) =
    add {
      Modlog(mod, teamOwner.some, Modlog.teamEdit, details = Some(teamName take 140))
    }

  def alert(msg: String) =
    add {
      Modlog("lishogi", none, Modlog.alert, details = Some(msg take 140))
    }

  def recent =
    coll
      .find(
        $or(
          $doc("mod"    -> $ne("lishogi")),
          $doc("action" -> $nin("selfCloseAccount", "modMessage")),
        ),
      )
      .sort($sort naturalDesc)
      .cursor[Modlog]()
      .gather[List](100)

  def wasUnengined(sus: Suspect) =
    coll.exists(
      $doc(
        "user"   -> sus.user.id,
        "action" -> Modlog.unengine,
      ),
    )

  def wasUnbooster(userId: User.ID) =
    coll.exists(
      $doc(
        "user"   -> userId,
        "action" -> Modlog.unbooster,
      ),
    )

  def userHistory(userId: User.ID): Fu[List[Modlog]] =
    coll.find($doc("user" -> userId)).sort($sort desc "date").cursor[Modlog]().gather[List](30)

  private def add(m: Modlog): Funit = {
    lila.mon.mod.log.create.increment()
    lila.log("mod").info(m.toString)
    coll.insert.one(m).void
  }

}
