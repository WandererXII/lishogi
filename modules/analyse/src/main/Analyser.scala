package lila.analyse

import shogi.format.forsyth.Sfen
import shogi.variant.Variant

import lila.common.Bus
import lila.game.Game
import lila.game.GameRepo
import lila.game.actorApi.InsertGame
import lila.hub.actorApi.map.TellIfExists

final class Analyser(
    gameRepo: GameRepo,
    analysisRepo: AnalysisRepo,
)(implicit ec: scala.concurrent.ExecutionContext) {

  def get(game: Game): Fu[Option[Analysis]] =
    analysisRepo byGame game

  def byId(id: Analysis.ID, variant: Variant, initialSfen: Option[Sfen]): Fu[Option[Analysis]] =
    analysisRepo.byId(id, variant, initialSfen)

  def save(analysis: Analysis): Funit =
    analysis.studyId match {
      case None =>
        gameRepo game analysis.id flatMap {
          _ ?? { game =>
            gameRepo.setAnalysed(game.id)
            analysisRepo.save(analysis) flatMap {
              case true =>
                sendAnalysisProgress(analysis, complete = true) >>- {
                  Bus.publish(
                    actorApi.AnalysisReady(game, analysis withDefaultStartEval game),
                    "analysisReady",
                  )
                  Bus.publish(InsertGame(game), "gameSearchInsert")
                }
              case false =>
                sendStoredAnalysis(
                  analysis,
                  analysisRepo.byId(game.id, game.variant, game.initialSfen),
                )
            }
          }
        }
      case Some(_) =>
        analysisRepo.save(analysis) flatMap {
          case true  => sendAnalysisProgress(analysis, complete = true)
          case false => sendStoredAnalysis(analysis, analysisRepo.byIdWithoutDefault(analysis.id))
        }
    }

  // a second work for the same id completed: keep the stored analysis,
  // but still complete the requesters of this work (e.g. its post-game studies)
  private def sendStoredAnalysis(analysis: Analysis, fetchStored: Fu[Option[Analysis]]): Funit =
    fetchStored flatMap { stored =>
      sendAnalysisProgress(
        stored.fold(analysis)(_.copy(postGameStudies = analysis.postGameStudies)),
        complete = true,
      )
    }

  def progress(analysis: Analysis): Funit = sendAnalysisProgress(analysis, complete = false)

  private def sendAnalysisProgress(analysis: Analysis, complete: Boolean): Funit =
    analysis.studyId match {
      case None => {
        if (analysis.postGameStudies.nonEmpty)
          Bus.publish(
            actorApi.PostGameStudyAnalysisProgress(analysis, complete),
            "studyAnalysisProgress",
          )
        gameRepo game analysis.id map {
          _ ?? { game =>
            Bus.publish(
              TellIfExists(
                analysis.id,
                actorApi.AnalysisProgress(
                  game = game,
                  variant = game.variant,
                  analysis = analysis withDefaultStartEval game,
                  complete = complete,
                ),
              ),
              "roundSocket",
            )
          }
        }
      }
      case Some(_) =>
        fuccess {
          Bus.publish(actorApi.StudyAnalysisProgress(analysis, complete), "studyAnalysisProgress")
        }
    }
}
