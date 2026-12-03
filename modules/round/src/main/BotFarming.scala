package lila.round

import lila.game.CrosstableApi
import lila.game.Game
import lila.game.GameRepo

final private class BotFarming(
    gameRepo: GameRepo,
    crosstableApi: CrosstableApi,
)(implicit ec: scala.concurrent.ExecutionContext) {

  val SAME_PLIES       = 20
  val SHORT_GAME_PLIES = 10
  val PREV_GAMES       = 2

  /* true if
   * - at least one bot
   * - rated
   * - recent game in same matchup (has same first SAME_PLIES or games is shorter than SHORT_GAME_PLIES) and same winner
   */
  def apply(g: Game): Fu[Boolean] =
    g.twoUserIds match {
      case Some((u1, u2)) if g.finished && g.rated && g.hasBot =>
        crosstableApi(u1, u2) flatMap { ct =>
          gameRepo.gamesFromSecondary(
            ct.results.reverse.map(_.gameId).filterNot(_ == g.id).take(PREV_GAMES),
          ) map {
            _ exists { prev =>
              g.winnerUserId == prev.winnerUserId &&
              (g.usis.size < SHORT_GAME_PLIES || g.usis.take(SAME_PLIES) == prev.usis.take(
                SAME_PLIES,
              ))
            }
          }
        }
      case _ => fuccess(false)
    }
}
