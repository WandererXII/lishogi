package lila.round

import scala.concurrent.duration._

import lila.game.Game
import lila.game.GameRepo

final class RecentTvGames(
    gameRepo: GameRepo,
) {
  // a game must stay here until it ends, see `refresh`
  private val memo = new lila.memo.ExpireSetMemo(2 hours)

  def get(gameId: Game.ID) = memo.get(gameId)

  def put(game: Game) = {
    gameRepo.setTv(game.id)
    memo put game.id
  }

  def refresh(gameId: Game.ID) = memo put gameId
}
