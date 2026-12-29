package lila.tv

import scala.concurrent.duration._

import lila.common.Icons
import lila.common.LightUser
import lila.game.Game
import lila.game.GameRepo
import lila.game.Pov
import lila.hub.Trouper
import lila.memo.CacheApi._
import lila.socket.Socket.SocketVersion

final class Tv(
    cacheApi: lila.memo.CacheApi,
    gameRepo: GameRepo,
    trouper: Trouper,
    gameProxyRepo: lila.round.GameProxyRepo,
)(implicit ec: scala.concurrent.ExecutionContext) {

  import ChannelTrouper._
  import Tv._

  private def roundProxyGame = gameProxyRepo.game _

  private val fallback = cacheApi.unit[Option[Game]] {
    _.expireAfterWrite(1 minute).buildAsyncFuture(_ => gameRepo.randomStandard)
  }

  private def currentGame(channel: Channel, id: Option[Game.ID]): Fu[Option[Game]] = {
    val game = id ?? roundProxyGame
    if (channel == Channel.Standard) game.dmap(_.filter(isActive)) orElse fallback.getUnit
    else game
  }

  def getGame(channel: Tv.Channel): Fu[Option[Game]] =
    trouper.ask[Option[Game.ID]](TvTrouper.GetGameId(channel, _)) flatMap {
      currentGame(channel, _)
    }

  def getGameAndHistory(channel: Tv.Channel): Fu[Option[(Game, SocketVersion, List[Pov])]] = {
    trouper.ask[GameIdAndHistory](TvTrouper.GetGameIdAndHistory(channel, _)) flatMap {
      case GameIdAndHistory(gameId, historyIds) => {
        for {
          current <- currentGame(channel, gameId)
          game    <- current ?? { g => gameProxyRepo.gameWithVersion(g.id) }
          games <-
            historyIds
              .map { id =>
                gameProxyRepo.gameIfPresent(id) orElse gameRepo.game(id)
              }
              .sequenceFu
              .dmap(_.flatten)
          history = games map Pov.first
        } yield game map { case (g, version) => (g, version, history) }
      }
    }
  }

  def getGames(channel: Tv.Channel, max: Int): Fu[List[Game]] =
    getGameIds(channel, max) flatMap {
      _.map(roundProxyGame).sequenceFu.map(_.flatten)
    }

  def getGameIds(channel: Tv.Channel, max: Int): Fu[List[Game.ID]] =
    trouper.ask[List[Game.ID]](TvTrouper.GetGameIds(channel, max, _))

  def getBestGame = getGame(Tv.Channel.Standard)

  def getChampions: Fu[Champions] =
    trouper.ask[Champions](TvTrouper.GetChampions.apply)
}

object Tv {
  import shogi.{ variant => V }

  import lila.rating.{ PerfType => P }

  case class Champion(
      user: LightUser,
      rating: Int,
      provisional: Boolean,
      gameId: Game.ID,
      color: shogi.Color,
  )
  case class Champions(channels: Map[Channel, Champion], anonymous: Set[Channel]) {
    def get = channels.get _
  }

  sealed abstract class Channel(
      val key: String,
      val icon: String,
      filters: Seq[Game => Boolean],
  ) {

    def filter(g: Game): Boolean = filters.forall { _(g) }

  }

  object Channel {

    case object Standard
        extends Channel(
          key = V.Standard.key,
          icon = Icons.standard,
          filters = Seq(variant(V.Standard), someHuman),
        )
    case object Minishogi
        extends Channel(
          key = V.Minishogi.key,
          icon = P.Minishogi.icon,
          filters = Seq(variant(V.Minishogi), someHuman),
        )
    case object Chushogi
        extends Channel(
          key = V.Chushogi.key,
          icon = P.Chushogi.icon,
          filters = Seq(variant(V.Chushogi), someHuman),
        )
    case object Annanshogi
        extends Channel(
          key = V.Annanshogi.key,
          icon = P.Annanshogi.icon,
          filters = Seq(variant(V.Annanshogi), someHuman),
        )
    case object Kyotoshogi
        extends Channel(
          key = V.Kyotoshogi.key,
          icon = P.Kyotoshogi.icon,
          filters = Seq(variant(V.Kyotoshogi), someHuman),
        )
    case object Checkshogi
        extends Channel(
          key = V.Checkshogi.key,
          icon = P.Checkshogi.icon,
          filters = Seq(variant(V.Checkshogi), someHuman),
        )
    case object Dobutsu
        extends Channel(
          key = V.Dobutsu.key,
          icon = P.Dobutsu.icon,
          filters = Seq(variant(V.Dobutsu), someHuman),
        )
    case object Computer
        extends Channel(
          key = "computer",
          icon = Icons.cpu,
          filters = Seq(someComputer),
        )

    val all = List(
      Standard,
      Minishogi,
      Chushogi,
      Annanshogi,
      Kyotoshogi,
      Checkshogi,
      Dobutsu,
      Computer,
    )
    val byKey = all.map { c =>
      c.key -> c
    }.toMap
  }

  private def someComputer(g: Game) = g.hasBot || g.hasAi
  private def someHuman(g: Game)    = g.hasHuman

  private def variant(variant: shogi.variant.Variant) =
    (g: Game) => g.variant == variant

}
