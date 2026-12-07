package lila.round

import scala.concurrent.duration._

import com.github.blemale.scaffeine.Cache

import lila.common.Bus
import lila.game.Game
import lila.user.User

final class PlayingUsers {

  // safety net for missed finish events, must outlast the longest clocked game (~56 hours)
  private val ttl = 2 days

  // user -> clocked games in progress, with when each was started or resumed
  private val playing: Cache[User.ID, Map[Game.ID, Long]] =
    lila.memo.CacheApi.scaffeineNoScheduler
      .expireAfterWrite(ttl)
      .build[User.ID, Map[Game.ID, Long]]()

  def apply(userId: User.ID): Boolean =
    playing.getIfPresent(userId).exists(_.values.exists(fresh(nowMillis)))

  private def fresh(now: Long)(since: Long) = now - since < ttl.toMillis

  private def add(game: Game): Unit = {
    val now = nowMillis
    game.userIds foreach { userId =>
      playing.asMap().updateWith(userId) { games =>
        Some(
          games.fold(Map.empty[Game.ID, Long])(_.filter { case (_, since) =>
            fresh(now)(since)
          }) + (game.id -> now),
        )
      }
    }
  }

  private def remove(game: Game): Unit = {
    val now = nowMillis
    game.userIds foreach { userId =>
      playing.asMap().updateWith(userId) {
        _.map(_.filter { case (id, since) => id != game.id && fresh(now)(since) })
          .filter(_.nonEmpty)
      }
    }
  }

  Bus.subscribeFun("startGame", "finishGame", "pauseGame", "resumeGame", "removeGame") {

    case lila.game.actorApi.FinishGame(game, _, _) if game.hasClock => remove(game)

    case lila.game.actorApi.RemoveGame(game) if game.hasClock => remove(game)

    case lila.game.actorApi.PauseGame(game) if game.hasClock => remove(game)

    case lila.game.actorApi.StartGame(game) if game.hasClock => add(game)

    case lila.game.actorApi.ResumeGame(game) if game.hasClock => add(game)
  }
}
