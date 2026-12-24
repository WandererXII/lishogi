package lila.shoginet

import scala.concurrent.duration._
import scala.util.Failure
import scala.util.Success
import scala.util.Try

import org.joda.time.DateTime
import reactivemongo.api.bson._

import lila.common.IpAddress
import lila.db.dsl._
import lila.shoginet.Client.Skill

final class ShoginetApi(
    repo: ShoginetRepo,
    moveDb: MoveDB,
    analysisBuilder: AnalysisBuilder,
    colls: ShoginetColls,
    monitor: Monitor,
    sink: lila.analyse.Analyser,
    puzzles: lila.puzzle.PuzzleApi,
    gameRepo: lila.game.GameRepo,
    socketExists: String => Fu[Boolean],
    config: ShoginetApi.Config,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    system: akka.actor.ActorSystem,
) {

  import BSONHandlers._
  import JsonApi.Request.CompleteAnalysis
  import JsonApi.Request.PartialAnalysis
  import ShoginetApi._

  private val workQueue =
    new lila.hub.DuctSequencer(maxSize = 256, timeout = 5 seconds, name = "shoginetApi")

  def keyExists(key: Client.Key) = repo.getEnabledClient(key).map(_.isDefined)

  def authenticateClient(req: JsonApi.Request, ip: IpAddress): Fu[Try[Client]] = {
    if (config.anonMode && req.shoginet.apikey.value.isEmpty) repo.getAnonClient
    else repo.getEnabledClient(req.shoginet.apikey)
  } map {
    case None => Failure(new Exception("Can't authenticate: invalid key or disabled client"))
    case Some(client) => config.clientVersion accept req.shoginet.version map (_ => client)
  } flatMap {
    case Success(client) => repo.updateClientInstance(client, req instance ip) map Success.apply
    case failure         => fuccess(failure)
  }

  def acquire(client: Client, slow: Boolean = false): Fu[Option[JsonApi.WorkPayload]] =
    (client.skill match {
      case Skill.Move | Skill.MoveStd => acquireMove(client)
      case Skill.Analysis             => acquireAnalysis(client, slow)
      case Skill.Puzzle               => acquirePuzzle(client)
      case Skill.All =>
        acquireMove(client) orElse acquireAnalysis(client, slow) orElse {
          !client.isAnon ?? acquirePuzzle(client)
        }
    }).monSuccess(_.shoginet.acquire)
      .recover { case e: Exception =>
        logger.error("Shoginet.acquire", e)
        none
      }

  private def acquireMove(client: Client): Fu[Option[JsonApi.WorkPayload]] =
    moveDb.acquire(client) map { _ map JsonApi.move }

  private def acquireAnalysis(client: Client, slow: Boolean): Fu[Option[JsonApi.WorkPayload]] =
    workQueue {
      colls.analysis
        .find(
          $doc(
            "acquired" $exists false,
            "lastTryByKey" $ne client.key, // client alternation
          ) ++ {
            slow ?? $doc("sender.system" -> true)
          },
        )
        .sort(
          $doc(
            "sender.system" -> 1, // user requests first, then lishogi auto analysis
            "createdAt"     -> 1,
          ),
        )
        .one[Work.Analysis]
        .flatMap {
          _ ?? { work =>
            repo.acquireAnalysis(work.id, client) inject work.some
          }
        }
    }.map { _ map JsonApi.analysis(config.analysisNodes) }

  private def acquirePuzzle(client: Client): Fu[Option[JsonApi.WorkPayload]] =
    workQueue {
      colls.puzzle
        .find(
          $doc(
            "acquired" $exists false,
            "lastTryByKey" $ne client.key, // client alternation
          ),
        )
        .sort($doc("createdAt" -> 1))
        .one[Work.Puzzle]
        .flatMap {
          _ ?? { work =>
            repo.updatePuzzle(work assignTo client) inject work.some
          }
        }
    }.map { _ map JsonApi.puzzle }

  def postMove(workId: Work.Id, client: Client, data: JsonApi.Request.PostMove): Funit =
    fuccess {
      moveDb.postResult(workId, client, data)
    }

  def postAnalysis(
      workId: Work.Id,
      client: Client,
      data: JsonApi.Request.PostAnalysis,
  ): Fu[PostAnalysisResult] =
    repo
      .getAnalysis(workId)
      .flatMap {
        case None =>
          Monitor.notFound(workId, "analysis", client)
          fufail(WorkNotFound)
        case Some(work) if work isAcquiredBy client =>
          data.completeOrPartial match {
            case complete: CompleteAnalysis =>
              {
                analysisBuilder(client, work, complete.analysis) flatMap { analysis =>
                  monitor.analysis(work, client, complete)
                  repo.deleteAnalysis(work.id) map { deleted =>
                    // include post-game studies added while the work was running
                    val pgs = deleted.fold(analysis.postGameStudies)(_.postGameStudies)
                    PostAnalysisResult.Complete(work, analysis.copy(postGameStudies = pgs))
                  }
                }
              } recoverWith { case e: Exception =>
                Monitor.failure(work, client, e)
                repo.releaseOrGiveUpAnalysis(work) >> fufail(e)
              }
            case partial: PartialAnalysis =>
              {
                // post-game study chapters show progress even if nobody watches the game
                fuccess(
                  work.game.studyId.isDefined || work.postGameStudies.nonEmpty,
                ) >>| socketExists(work.game.id)
              } flatMap {
                case true =>
                  analysisBuilder.partial(client, work, partial.analysis) map { analysis =>
                    PostAnalysisResult.Partial(analysis)
                  }
                case false => fuccess(PostAnalysisResult.UnusedPartial)
              }
          }
        case Some(work) =>
          Monitor.notAcquired(work, client)
          fufail(NotAcquired)
      }
      .chronometer
      .logIfSlow(200, logger) {
        case PostAnalysisResult.Complete(_, res) => s"post analysis for ${res.id}"
        case PostAnalysisResult.Partial(res)     => s"partial analysis for ${res.id}"
        case PostAnalysisResult.UnusedPartial    => s"unused partial analysis"
      }
      .result
      .flatMap {
        case r @ PostAnalysisResult.Complete(work, res) => {
          val puzs = PuzzleFinder(work, res)
          repo.addPuzzles(puzs) >> sink.save(res).inject(r)
        }
        case r @ PostAnalysisResult.Partial(res)  => sink progress res inject r
        case r @ PostAnalysisResult.UnusedPartial => fuccess(r)
      }

  def abort(workId: Work.Id, client: Client): Funit =
    workQueue {
      repo.getAnalysis(workId).map(_.filter(_ isAcquiredBy client)) flatMap {
        _ ?? { work =>
          Monitor.abort(client)
          repo.releaseOrGiveUpAnalysis(work)
        }
      }
    }

  def userAnalysisExists(gameId: String) =
    colls.analysis.exists(
      $doc(
        "game.id"       -> gameId,
        "sender.system" -> false,
      ),
    )

  def postPuzzle(
      workId: Work.Id,
      client: Client,
      data: JsonApi.Request.PostPuzzle,
  ): Funit =
    repo
      .getPuzzle(workId)
      .flatMap {
        case None =>
          Monitor.notFound(workId, "puzzle", client)
          fufail(WorkNotFound)
        case Some(work) if work isAcquiredBy client =>
          (data.puzzle ?? { puz =>
            // registered players of the source game, so the puzzle shows on their "from my games" page
            work.source.game.?? { g =>
              gameRepo.light.game(g.id).dmap(_.??(_.players.flatMap(_.userId)))
            } flatMap { users =>
              puzzles.submissions
                .addNew(
                  sfen = puz.sfen,
                  line = puz.line,
                  themes = puz.themes,
                  source = work.source.game.map(_.id).toRight(work.source.user.flatMap(_.author)),
                  submittedBy = work.source.user.map(_.submittedBy),
                  users = users,
                )
                .map2(id => Monitor.newPuzzle(id.value, client))
            }
          }) >> repo.deletePuzzle(work)
        case Some(work) =>
          Monitor.notAcquired(work, client)
          fufail(NotAcquired)
      }

  def status =
    monitor.statusCache.get {} map { c =>
      import play.api.libs.json.Json
      def statusFor(s: Monitor.StatusFor) =
        Json.obj(
          "acquired" -> s.acquired,
          "queued"   -> s.queued,
        )
      Json.obj(
        "analysis" -> Json.obj(
          "user"   -> statusFor(c.user),
          "system" -> statusFor(c.system),
        ),
        "puzzles" -> statusFor(c.puzzles),
      )
    }

  // returns the sfens that were refused
  def addPuzzles(
      sfens: List[shogi.format.forsyth.Sfen],
      source: Option[String],
      submittedBy: String,
  ): Fu[List[shogi.format.forsyth.Sfen]] = {
    val parsed = sfens.map { sfen =>
      sfen -> sfen.toPosition(shogi.variant.Standard).filter(_.playable(strict = true))
    }
    val positions = parsed.flatMap(_._2).distinctBy(_.toSfenWithoutMoveNumber)
    repo.queuedSyntheticSfens(positions.map(_.toSfenWithoutMoveNumber.value)) flatMap { queued =>
      val puzs = positions
        .filterNot(p => queued(p.toSfenWithoutMoveNumber.value))
        .map { position =>
          Work.Puzzle(
            _id = Work.makeId,
            game = Work.Game(
              id = "synthetic",
              initialSfen = position.toSfenWithoutMoveNumber.some,
              studyId = none,
              variant = position.variant,
              moves = "",
            ),
            engine =
              if (ShoginetApi.forYaneuraOu(position)) lila.game.EngineConfig.Engine.YaneuraOu.name
              else lila.game.EngineConfig.Engine.Fairy.name,
            source = Work.Puzzle.Source(
              game = none,
              user = Work.Puzzle.Source
                .FromUser(
                  submittedBy = submittedBy,
                  author = source,
                )
                .some,
            ),
            tries = 0,
            lastTryByKey = none,
            acquired = none,
            createdAt = DateTime.now,
          )
        }
      (puzs.nonEmpty ?? repo.addPuzzles(puzs)) inject parsed.collect {
        case (sfen, pos) if pos.fold(true)(p => queued(p.toSfenWithoutMoveNumber.value)) => sfen
      }
    }
  }

  def queuedPuzzles(userId: String): Fu[Int] =
    repo.countUserPuzzles(userId)

  private[shoginet] def createClient(userId: Client.UserId): Fu[Client] = {
    val client = Client(
      _id = Client.makeKey,
      userId = userId,
      skill = Skill.Analysis,
      instance = None,
      enabled = true,
      createdAt = DateTime.now,
    )
    repo addClient client inject client
  }
}

object ShoginetApi {

  import lila.base.LilaException

  case class Config(
      anonMode: Boolean,
      analysisNodes: Int,
      clientVersion: Client.ClientVersion,
  )

  private def materialCount(position: shogi.Position): Map[shogi.Role, Int] = {
    val onBoard = position.board.pieces.values.toList
      .map { p =>
        position.variant.unpromoteRoleForHand(p.role).getOrElse(p.role): shogi.Role
      }
      .groupMapReduce(identity)(_ => 1)(_ + _)
    position.variant.handRoles.foldLeft(onBoard) { (acc, role) =>
      val inHands = position.hands.sente(role) + position.hands.gote(role)
      acc.updated(role, acc.getOrElse(role, 0) + inHands)
    }
  }

  private lazy val standardMaterial = materialCount(shogi.Position(shogi.variant.Standard))

  // YaneuraOu only supports positions that don't exceed standard shogi material
  private[shoginet] def forYaneuraOu(position: shogi.Position): Boolean =
    position.variant.standard && materialCount(position).forall { case (role, n) =>
      n <= standardMaterial.getOrElse(role, 0)
    }

  case object WorkNotFound extends LilaException {
    val message = "The work has disappeared"
  }

  case object GameNotFound extends LilaException {
    val message = "The game has disappeared"
  }

  case object NotAcquired extends LilaException {
    val message = "The work was distributed to someone else"
  }

  sealed trait PostAnalysisResult
  object PostAnalysisResult {
    case class Complete(work: Work.Analysis, analysis: lila.analyse.Analysis)
        extends PostAnalysisResult
    case class Partial(analysis: lila.analyse.Analysis) extends PostAnalysisResult
    case object UnusedPartial                           extends PostAnalysisResult
  }
}
