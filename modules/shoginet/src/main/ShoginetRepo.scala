package lila.shoginet

import scala.concurrent.duration._

import org.joda.time.DateTime
import reactivemongo.api.bson._

import lila.db.dsl._
import lila.memo.CacheApi._

final private class ShoginetRepo(
    colls: ShoginetColls,
    cacheApi: lila.memo.CacheApi,
)(implicit ec: scala.concurrent.ExecutionContext) {

  import BSONHandlers._

  val analysisColl = colls.analysis
  val puzzleColl   = colls.puzzle
  val clientColl   = colls.client

  private val clientCache = cacheApi[Client.Key, Option[Client]](16, "shoginet.client") {
    _.expireAfterWrite(10 minutes)
      .buildAsyncFuture { key =>
        clientColl.one[Client](selectClient(key))
      }
  }

  def getClient(key: Client.Key)        = clientCache get key
  def getEnabledClient(key: Client.Key) = getClient(key).map { _.filter(_.enabled) }
  // stored anon doc if any (None when disabled), else the default anon client
  def getAnonClient: Fu[Option[Client]] =
    getClient(Client.anon.key).map {
      case Some(client) => client.enabled option client
      case None         => Client.anon.some
    }
  def updateClient(client: Client): Funit =
    clientColl.update.one(selectClient(client.key), client, upsert = true).void >>-
      clientCache.invalidate(client.key)
  def updateClientInstance(client: Client, instance: Client.Instance): Fu[Client] =
    client.updateInstance(instance).fold(fuccess(client)) { updated =>
      updateClient(updated) inject updated
    }
  def addClient(client: Client) = clientColl.insert.one(client)
  def deleteClient(key: Client.Key) =
    clientColl.delete.one(selectClient(key)) >>- clientCache.invalidate(key)
  def enableClient(key: Client.Key, enabled: Boolean): Funit =
    clientColl.update.one(selectClient(key), $set("enabled" -> enabled)).void >>- clientCache
      .invalidate(
        key,
      )
  def allRecentClients =
    clientColl.list[Client](
      $doc(
        "instance.seenAt" $gt Client.Instance.recentSince,
      ),
    )

  def lishogiClients =
    clientColl.list[Client](
      $doc(
        "enabled" -> true,
        "userId" $startsWith "lishogi-",
      ),
    )

  def addAnalysis(ana: Work.Analysis) = analysisColl.insert.one(ana).void
  def getAnalysis(id: Work.Id)        = analysisColl.find(selectWork(id)).one[Work.Analysis]

  // Analysis works are updated field by field, not replaced with a possibly stale copy:
  // Analyser adds requesters while clients acquire and complete the work.
  def acquireAnalysis(id: Work.Id, client: Client) =
    analysisColl.update
      .one(
        selectWork(id),
        $set(
          "acquired"     -> Work.Acquired(client.key, client.userId, DateTime.now),
          "lastTryByKey" -> client.key,
        ) ++ $inc("tries" -> 1),
      )
      .void

  def releaseOrGiveUpAnalysis(ana: Work.Analysis): Funit =
    if (ana.isOutOfTries) deleteAnalysis(ana.id).void >>- logger.warn(s"Give up on analysis $ana")
    else analysisColl.update.one(selectWork(ana.id), $unset("acquired")).void

  // returns the work as it was when deleted, with requesters added since it was read
  def deleteAnalysis(id: Work.Id): Fu[Option[Work.Analysis]] =
    analysisColl.findAndModify(selectWork(id), analysisColl.removeModifier) map {
      _.result[Work.Analysis]
    }

  // a user takes over a system request (even one already being computed, so the game page
  // shows it as requested), a post-game study is informed once it's done;
  // false if the post-game study wasn't added because the work no longer exists
  def addAnalysisRequester(id: Work.Id, sender: Work.Sender): Fu[Boolean] =
    (!sender.system ?? analysisColl.update
      .one(
        selectWork(id) ++ $doc("sender.system" -> true),
        $set("sender" -> sender),
      )
      .void) >>
      sender.postGameStudy.fold(fuTrue) { pgs =>
        analysisColl.update.one(selectWork(id), $addToSet("postGameStudies" -> pgs)).map(_.n > 0)
      }

  def addPuzzle(puzzle: Work.Puzzle)         = puzzleColl.insert.one(puzzle).void
  def addPuzzles(puzzles: List[Work.Puzzle]) = puzzleColl.insert.many(puzzles).void
  def getPuzzle(id: Work.Id)                 = puzzleColl.find(selectWork(id)).one[Work.Puzzle]
  def countUserPuzzles(userId: String) =
    puzzleColl.countSel($doc("source.user.submittedBy" -> userId))
  // initial sfens of user-submitted positions already waiting in the queue
  def queuedSyntheticSfens(sfens: List[String]): Fu[Set[String]] =
    sfens.nonEmpty ?? puzzleColl.distinctEasy[String, Set](
      "game.initialSfen",
      $doc("game.id" -> "synthetic", "game.initialSfen" $in sfens),
    )
  def updatePuzzle(puzzle: Work.Puzzle) = puzzleColl.update.one(selectWork(puzzle.id), puzzle).void
  def deletePuzzle(puzzle: Work.Puzzle) = puzzleColl.delete.one(selectWork(puzzle.id)).void
  def giveUpPuzzle(puzzle: Work.Puzzle) =
    deletePuzzle(puzzle) >>- logger.warn(s"Give up on puzzle $puzzle")
  def updateOrGiveUpPuzzle(puzzle: Work.Puzzle) =
    if (puzzle.isOutOfTries) giveUpPuzzle(puzzle) else updatePuzzle(puzzle)

  object status {
    private def system(v: Boolean)   = $doc("sender.system" -> v)
    private def acquired(v: Boolean) = $doc("acquired" $exists v)

    def compute =
      for {
        all            <- analysisColl.countSel($empty)
        userAcquired   <- analysisColl.countSel(system(false) ++ acquired(true))
        userQueued     <- analysisColl.countSel(system(false) ++ acquired(false))
        systemAcquired <- analysisColl.countSel(system(true) ++ acquired(true))
        systemQueued =
          all - userAcquired - userQueued - systemAcquired // because counting this is expensive (no useful index)
        puzzleAcquired <- puzzleColl.countSel(acquired(true))
        puzzleQueued   <- puzzleColl.countSel(acquired(false))
      } yield Monitor.Status(
        user = Monitor.StatusFor(acquired = userAcquired, queued = userQueued),
        system = Monitor
          .StatusFor(acquired = systemAcquired, queued = systemQueued),
        puzzles = Monitor.StatusFor(
          acquired = puzzleAcquired,
          queued = puzzleQueued,
        ),
      )
  }

  def getSimilarAnalysis(work: Work.Analysis): Fu[Option[Work.Analysis]] =
    analysisColl.one[Work.Analysis]($doc("game.id" -> work.game.id))

  def selectWork(id: Work.Id)       = $id(id.value)
  def selectClient(key: Client.Key) = $id(key.value)

  // all keys matching a key or a username (one user may have several keys)
  private[shoginet] def toKeys(keyOrUser: String): Fu[List[Client.Key]] =
    clientColl.primitive[String](
      $or(
        "_id" $eq keyOrUser,
        "userId" $eq lila.user.User.normalize(keyOrUser),
      ),
      "_id",
    ) map { _.map(Client.Key.apply) }
}
