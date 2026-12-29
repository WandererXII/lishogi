package lila.tv

import scala.concurrent.Promise
import scala.concurrent.duration._

import play.api.libs.json.Json

import akka.pattern.{ ask => actorAsk }

import lila.common.Bus
import lila.game.Game
import lila.hub.Trouper

final private[tv] class TvTrouper(
    renderer: lila.hub.actors.Renderer,
    lightUserApi: lila.user.LightUserApi,
    recentTvGames: lila.round.RecentTvGames,
    gameProxyRepo: lila.round.GameProxyRepo,
    rematches: lila.game.Rematches,
)(implicit ec: scala.concurrent.ExecutionContext)
    extends Trouper {

  import TvTrouper._

  Bus.subscribe(this, "startGame", "resumeGame")

  private val channelTroupers: Map[Tv.Channel, ChannelTrouper] = Tv.Channel.all.map { c =>
    c -> new ChannelTrouper(c, onSelect = this.!, gameProxyRepo.game, rematches.getAcceptedId)
  }.toMap

  private var channelChampions  = Map[Tv.Channel, Tv.Champion]()
  private var anonymousChannels = Set.empty[Tv.Channel]

  private var currentGameIds = Map[Tv.Channel, Game.ID]()

  private def forward[A](channel: Tv.Channel, msg: Any) = {
    channelTroupers get channel foreach { _ ! msg }
  }

  private def addCandidate(g: Game): Unit =
    if (g.hasClock)
      channelTroupers collect {
        case (chan, trouper) if chan.filter(g) => trouper
      } foreach (_ addCandidate g)

  protected val process: Trouper.Receive = {

    case GetGameId(channel, promise) =>
      forward(channel, ChannelTrouper.GetGameId(promise))

    case GetGameIdAndHistory(channel, promise) =>
      forward(channel, ChannelTrouper.GetGameIdAndHistory(promise))

    case GetGameIds(channel, max, promise) =>
      forward(channel, ChannelTrouper.GetGameIds(max, promise))

    case GetChampions(promise) => promise success Tv.Champions(channelChampions, anonymousChannels)

    case lila.game.actorApi.StartGame(g)  => addCandidate(g)
    case lila.game.actorApi.ResumeGame(g) => addCandidate(g)

    case s @ TvTrouper.Select =>
      currentGameIds.values foreach recentTvGames.refresh
      channelTroupers.foreach(_._2 ! s)

    case Selected(channel, game) =>
      import lila.socket.Socket.makeMessage
      // only players with an account can be champions
      val champion = (for {
        p <- game.players
        u <- p.userId flatMap lightUserApi.sync
        r <- p.rating
      } yield (p, u, r)).sortBy { case (p, _, r) =>
        if (!p.isHuman) {
          if (channel.key == "computer") (Int.MaxValue / 2) + r
          else Int.MinValue
        } else r
      }.lastOption
      champion match {
        case Some((p, u, r)) =>
          channelChampions += (channel -> Tv.Champion(
            u,
            r,
            p.provisional,
            game.id,
            game.firstColor,
          ))
          anonymousChannels -= channel
        case None =>
          channelChampions -= channel
          anonymousChannels += channel
      }
      recentTvGames.put(game)
      currentGameIds += (channel -> game.id)
      val data = Json.obj(
        "channel" -> channel.key,
        "id"      -> game.id,
        "color"   -> game.firstColor.name,
        "player" -> champion.map { case (p, u, r) =>
          Json
            .obj(
              "name"   -> u.name,
              "title"  -> u.title,
              "rating" -> r,
            )
            .add("countryCode" -> u.countryCode)
            .add("provisional" -> p.provisional)
        },
      )
      Bus.publish(lila.hub.actorApi.tv.TvSelect(game.id, data), "tvSelect")
      if (channel == Tv.Channel.Standard) {
        implicit def timeout = lila.tv.makeTimeout(100 millis)
        actorAsk(renderer.actor, actorApi.RenderFeaturedTv(game)) foreach {
          case actorApi.FeaturedTvHtml(embedHtml, lobbyHtml) =>
            def msg(html: String) =
              makeMessage(
                "featured",
                Json.obj(
                  "html"  -> html,
                  "color" -> game.firstColor.name,
                  "id"    -> game.id,
                ),
              )
            val event =
              lila.hub.actorApi.game.ChangeFeatured(game.id, msg(embedHtml), msg(lobbyHtml))
            Bus.publish(event, "changeFeaturedGame")
        }
      }
  }
}

private[tv] object TvTrouper {

  case class GetGameId(channel: Tv.Channel, promise: Promise[Option[Game.ID]])
  case class GetGameIds(channel: Tv.Channel, max: Int, promise: Promise[List[Game.ID]])

  case class GetGameIdAndHistory(
      channel: Tv.Channel,
      promise: Promise[ChannelTrouper.GameIdAndHistory],
  )

  case object Select
  case class Selected(channel: Tv.Channel, game: Game)

  case class GetChampions(promise: Promise[Tv.Champions])
}
