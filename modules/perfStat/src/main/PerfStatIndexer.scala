package lila.perfStat

import scala.concurrent.duration._

import reactivemongo.api.ReadPreference

import lila.game.Game
import lila.game.GameRepo
import lila.game.Pov
import lila.game.Query
import lila.rating.PerfType
import lila.user.User

final class PerfStatIndexer(
    gameRepo: GameRepo,
    storage: PerfStatStorage,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    system: akka.actor.ActorSystem,
) {

  // first-time scans of a user's game history, one at a time
  private val indexQueue =
    new lila.hub.DuctSequencer(maxSize = 64, timeout = 1 minute, name = "perfStatIndexer")

  // every write of one perf_stat document (live updates and the first-time index) runs here, in order.
  // The timeout must outlast a full scan, or a live update could run while the scan is still going.
  private val docQueue = new lila.hub.DuctSequencers(
    maxSize = 64,
    expiration = 10 minutes,
    timeout = 5 minutes,
    name = "perfStat",
  )

  // same rule for live updates and the first-time index
  private def countable(game: Game) = game.bothPlayersHaveMoved

  private[perfStat] def userPerf(user: User, perfType: PerfType): Fu[PerfStat] =
    indexQueue {
      docQueue(PerfStat.makeId(user.id, perfType)) {
        storage.find(user.id, perfType) getOrElse index(user.id, perfType)
      }
    }

  private def index(userId: User.ID, perfType: PerfType): Fu[PerfStat] =
    gameRepo
      .sortedCursor(
        Query.user(userId) ++
          Query.finished ++
          Query.pliesGt(1) ++
          Query.variant(PerfType variantOf perfType),
        Query.sortChronological,
        readPreference = ReadPreference.secondaryPreferred,
      )
      .fold(PerfStat.init(userId, perfType)) {
        case (perfStat, game) if game.perfType == perfType && countable(game) =>
          Pov.ofUserId(game, userId).fold(perfStat)(perfStat.agg)
        case (perfStat, _) => perfStat
      }
      .flatMap { ps =>
        storage insert ps recover lila.db.recoverDuplicateKey(_ => ()) inject ps
      }
      .mon(_.perfStat.indexTime)

  def addGame(game: Game): Funit =
    countable(game) ?? game.players
      .flatMap { player =>
        player.userId.map { userId =>
          addPov(Pov(game, player), userId)
        }
      }
      .sequenceFu
      .void

  private def addPov(pov: Pov, userId: User.ID): Funit =
    docQueue(PerfStat.makeId(userId, pov.game.perfType)) {
      storage.find(userId, pov.game.perfType) flatMap {
        _ ?? { perfStat =>
          storage.update(perfStat agg pov)
        }
      }
    }
}
