package lila.round

import scala.concurrent.duration._

import lila.common.Bus
import lila.user.User

final class PlayingUsers {

  // only a safety net for missed finish events: must outlast the longest clocked game
  // (2 x 180 min + 1000 plies x 180 s byoyomi/increment is about 56 hours)
  private val playing = new lila.memo.ExpireSetMemo(3 days)

  def apply(userId: User.ID): Boolean = playing get userId

  Bus.subscribeFun("startGame", "finishGame", "pauseGame", "resumeGame") {

    case lila.game.actorApi.FinishGame(game, _, _) if game.hasClock =>
      game.userIds.some.filter(_.nonEmpty) foreach playing.removeAll

    case lila.game.actorApi.PauseGame(game) if game.hasClock =>
      game.userIds.some.filter(_.nonEmpty) foreach playing.removeAll

    case lila.game.actorApi.StartGame(game) if game.hasClock =>
      game.userIds.some.filter(_.nonEmpty) foreach playing.putAll

    case lila.game.actorApi.ResumeGame(game) if game.hasClock =>
      game.userIds.some.filter(_.nonEmpty) foreach playing.putAll
  }
}
