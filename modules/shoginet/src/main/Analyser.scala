package lila.shoginet

import scala.concurrent.duration._
import scala.util.chaining._

import org.joda.time.DateTime

import lila.analyse.AnalysisRepo
import lila.common.Bus
import lila.game.Game
import lila.hub.actorApi.shoginet.StudyChapterReply

final class Analyser(
    repo: ShoginetRepo,
    analysisRepo: AnalysisRepo,
    gameRepo: lila.game.GameRepo,
    evalCache: ShoginetEvalCache,
    limiter: Limiter,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    system: akka.actor.ActorSystem,
) {

  val maxPlies = 225

  private val workQueue =
    new lila.hub.DuctSequencer(maxSize = 256, timeout = 5 seconds, "shoginetAnalyser")

  def apply(game: Game, sender: Work.Sender): Fu[Boolean] =
    if (!game.analysable) fuFalse
    else
      (game.metadata.analysed ?? analysisRepo.exists(game.id)) flatMap {
        case true => fuFalse
        case _    =>
          // post-game study chapters share the queued study works limit with plain chapters
          val studyRequest = sender.postGameStudy.isDefined
          limiter(sender, ignoreConcurrentCheck = studyRequest) flatMap { accepted =>
            accepted ?? {
              makeWork(game, sender) pipe { work =>
                workQueue {
                  repo getSimilarAnalysis work flatMap {
                    case Some(similar) =>
                      repo.addAnalysisRequester(similar.id, sender) flatMap { added =>
                        // the work was completed or given up meanwhile
                        !added ?? addGameWork(work)
                      }
                    case _ => addGameWork(work)
                  }
                }
              }
            } inject accepted
          }
      }

  def apply(gameId: String, sender: Work.Sender): Fu[Boolean] =
    gameRepo game gameId flatMap { _ ?? { apply(_, sender) } }

  def postGameStudy(gameId: String, sender: Work.Sender): Fu[Boolean] =
    gameRepo game gameId flatMap {
      _ ?? { g =>
        analysisRepo.byGame(g) flatMap {
          case Some(analysis) =>
            sender.postGameStudy foreach { pgs =>
              Bus.publish(
                lila.analyse.actorApi
                  .StudyAnalysisProgress(
                    analysis.copy(id = pgs.chapterId, studyId = pgs.studyId.some),
                    complete = true,
                  ),
                "studyAnalysisProgress",
              )
            }
            fuTrue
          case _ => apply(g, sender)
        }
      }
    }

  def study(req: lila.hub.actorApi.shoginet.StudyChapterRequest): Fu[StudyChapterReply] =
    analysisRepo.byId(req.chapterId, req.variant, req.initialSfen) flatMap {
      case Some(analysis) =>
        // already analysed (the merge didn't complete): deliver it again
        Bus.publish(
          lila.analyse.actorApi.StudyAnalysisProgress(analysis, complete = true),
          "studyAnalysisProgress",
        )
        fuccess(StudyChapterReply.AlreadyRequested)
      case _ if !Game.analysableVariants(req.variant) => fuccess(StudyChapterReply.Declined)
      case _ => {
        import req._
        val sender = Work.Sender(req.userId.some, none, none, mod = false, system = false)
        limiter(sender, ignoreConcurrentCheck = true) flatMap { accepted =>
          if (!accepted) {
            logger.info(s"Study request declined: ${req.studyId}/${req.chapterId} by $sender")
            fuccess(StudyChapterReply.Declined)
          } else {
            val work = makeWork(
              game = Work.Game(
                id = chapterId,
                initialSfen = initialSfen,
                studyId = studyId.some,
                variant = variant,
                moves = moves take maxPlies map (_.usi) mkString " ",
              ),
              puzzleWorthy = false,
              // odd when gote moves first, so the analysis doesn't get reversed
              startPly = initialSfen.flatMap(_.toPosition(variant)).fold(0)(_.startedAtPly),
              sender = sender,
            )
            workQueue {
              repo getSimilarAnalysis work flatMap {
                case Some(_) => fuccess(StudyChapterReply.AlreadyRequested)
                case None =>
                  lila.mon.shoginet.analysis.requestCount("study").increment()
                  evalCache skipPositions work.game flatMap { skipPositions =>
                    lila.mon.shoginet.analysis.evalCacheHits.record(skipPositions.size)
                    repo addAnalysis work.copy(skipPositions = skipPositions)
                  } inject StudyChapterReply.Queued
              }
            }
          }
        }
      }
    }

  private def addGameWork(work: Work.Analysis): Funit = {
    lila.mon.shoginet.analysis.requestCount("game").increment()
    evalCache skipPositions work.game flatMap { skipPositions =>
      lila.mon.shoginet.analysis.evalCacheHits.record(skipPositions.size)
      repo addAnalysis work.copy(skipPositions = skipPositions)
    }
  }

  private def makeWork(game: Game, sender: Work.Sender): Work.Analysis =
    makeWork(
      game = Work.Game(
        id = game.id,
        initialSfen = game.initialSfen,
        studyId = none,
        variant = game.variant,
        moves = game.usis.take(maxPlies).map(_.usi).mkString(" "),
      ),
      startPly = game.position.startedAtPly,
      puzzleWorthy = game.userRatings.exists(_ > 1600),
      sender = sender,
    )

  private def makeWork(
      game: Work.Game,
      startPly: Int,
      puzzleWorthy: Boolean,
      sender: Work.Sender,
  ): Work.Analysis =
    Work.Analysis(
      _id = Work.makeId,
      sender = sender,
      game = game,
      engine = lila.game.EngineConfig.Engine(game.initialSfen, game.variant, none).name,
      startPly = startPly,
      tries = 0,
      lastTryByKey = none,
      acquired = none,
      skipPositions = Nil,
      postGameStudies = sender.postGameStudy.toSet,
      puzzleWorthy = puzzleWorthy,
      createdAt = DateTime.now,
    )
}
