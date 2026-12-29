package controllers

import scala.util.chaining._

import play.api.http.ContentTypes
import play.api.libs.json._
import views._

import lila.api.Context
import lila.app._
import lila.game.Pov

final class Tv(
    env: Env,
    apiC: => Api,
    gameC: => Game,
) extends LilaController(env) {

  def index = onChannel(lila.tv.Tv.Channel.Standard.key)

  def onChannel(chanKey: String) = {
    Open { implicit ctx =>
      (lila.tv.Tv.Channel.byKey get chanKey) ?? lishogiTv
    }
  }

  def channels =
    apiC.ApiRequest { _ => channelsJson dmap Api.Data.apply }

  private[controllers] def channelsJson: Fu[JsValue] = {
    import lila.game.JsonView.colorWrites
    implicit val championWrites: OWrites[lila.tv.Tv.Champion] = OWrites { c =>
      Json
        .obj(
          "user"   -> c.user,
          "rating" -> c.rating,
          "gameId" -> c.gameId,
          "color"  -> c.color,
        )
        .add("provisional" -> c.provisional)
    }
    env.tv.tv.getChampions map {
      _.channels map { case (chan, champ) => chan.key -> champ }
    } map { Json.toJson(_) }
  }

  private def lishogiTv(channel: lila.tv.Tv.Channel)(implicit ctx: Context) = {
    OptionFuResult(env.tv.tv getGameAndHistory channel) { case (game, version, history) =>
      val flip = getBool("flip")
      val pov  = if (flip) Pov second game else Pov first game
      val onTv = lila.round.OnLishogiTv(channel.key, flip)
      negotiate(
        html = env.tournament.api.gameView.watcher(pov.game) flatMap { tour =>
          env.api.roundApi.watcher(pov, tour, tv = onTv.some) zip
            env.tv.tv.getChampions map { case (data, champions) =>
              Ok(html.tv.index(channel, champions, pov, data, version, history)).noCache
            }
        },
        json = env.api.roundApi.watcher(pov, none, tv = onTv.some) dmap { Ok(_) },
      )
    }
  }

  def games = gamesChannel(lila.tv.Tv.Channel.Standard.key)

  def gamesChannel(chanKey: String) =
    Open { implicit ctx =>
      lila.tv.Tv.Channel.byKey.get(chanKey) ?? { channel =>
        env.tv.tv.getChampions zip env.tv.tv.getGames(channel, 12) map { case (champs, games) =>
          Ok(html.tv.games(channel, games map Pov.first, champs)).noCache
        }
      }
    }

  def apiGamesChannel(chanKey: String) =
    Action.async { req =>
      lila.tv.Tv.Channel.byKey.get(chanKey) ?? { channel =>
        env.tv.tv.getGameIds(channel, getInt("nb", req).fold(10)(_ atMost 20)) map { gameIds =>
          val config =
            lila.api.GameApiV2.ByIdsConfig(
              ids = gameIds,
              format = lila.api.GameApiV2.Format byRequest req,
              flags = gameC.requestNotationFlags(req, extended = false).copy(delayMoves = false),
              perSecond = lila.common.config.MaxPerSecond(20),
            )
          noProxyBuffer(Ok.chunked(env.api.gameApiV2.exportByIds(config)))
            .as(gameC.gameContentType(config))
        }
      }
    }

  def feed =
    Action.async {
      import lila.app.makeTimeout.short
      import akka.pattern.ask
      import lila.round.TvBroadcast
      import play.api.libs.EventSource
      env.round.tvBroadcast ? TvBroadcast.Connect mapTo
        manifest[TvBroadcast.SourceType] map { source =>
          Ok.chunked(source via EventSource.flow).as(ContentTypes.EVENT_STREAM) pipe noProxyBuffer
        }
    }

  def frame =
    Action.async { implicit req =>
      {
        env.tv.tv.getBestGame map {
          case None       => NotFound
          case Some(game) => Ok(views.html.tv.embed(Pov first game))
        }
      }
    }
}
