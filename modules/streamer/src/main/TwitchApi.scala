package lila.streamer

import scala.concurrent.ExecutionContext
import scala.concurrent.duration._

import play.api.libs.json._
import play.api.libs.ws.WSClient

import lila.common.config.Secret

final private class TwitchApi(ws: WSClient, config: TwitchConfig)(implicit ec: ExecutionContext) {

  import Stream.Twitch
  import Twitch.Reads._

  private val requestTimeout = 10.seconds

  private var tmpToken = Secret("init")

  // so the first fetch doesn't fail on the placeholder token
  private lazy val initToken: Funit =
    renewToken.recover { case e: Exception => logger.warn(e.getMessage) }

  def fetchStreams(
      streamers: List[Streamer],
      page: Int,
      pagination: Option[Twitch.Pagination],
  ): Fu[List[Twitch.TwitchStream]] =
    (config.clientId.nonEmpty && config.secret.value.nonEmpty && config.gameId.nonEmpty && page < 10) ?? {
      val query = List(
        "game_id" -> config.gameId,  // shogi-2010
        "game_id" -> config.gameId2, // shogi
        "first"   -> "100",          // max results per page
      ) ::: List(
        pagination.flatMap(_.cursor).map { "after" -> _ },
      ).flatten
      initToken >> ws
        .url("https://api.twitch.tv/helix/streams")
        .withQueryStringParameters(query: _*)
        .withHttpHeaders(
          "Client-ID"     -> config.clientId,
          "Authorization" -> s"Bearer ${tmpToken.value}",
        )
        .withRequestTimeout(requestTimeout)
        .get()
        .flatMap {
          case res if res.status == 200 =>
            res.body[JsValue].validate[Twitch.Result](twitchResultReads) match {
              case JsSuccess(result, _) => fuccess(result)
              case JsError(err) => fufail(s"twitch $err ${lila.log.http(res.status, res.body)}")
            }
          case res if res.status == 401 && res.body.contains("Invalid OAuth token") =>
            logger.warn("Renewing twitch API token")
            renewToken >> fufail[Twitch.Result]("twitch API token renewed, streams not fetched")
          case res => fufail(s"twitch ${lila.log.http(res.status, res.body)}")
        }
        .monSuccess(_.tv.streamer.twitch)
        .flatMap { result =>
          if (result.data.exists(_.nonEmpty))
            fetchStreams(streamers, page + 1, result.pagination) map (result.liveStreams ::: _)
          else fuccess(Nil)
        }
    }

  private def renewToken: Funit =
    ws.url("https://id.twitch.tv/oauth2/token")
      .withQueryStringParameters(
        "client_id"     -> config.clientId,
        "client_secret" -> config.secret.value,
        "grant_type"    -> "client_credentials",
      )
      .withRequestTimeout(requestTimeout)
      .post(Map.empty[String, String])
      .flatMap {
        case res if res.status == 200 =>
          res.body[JsValue].asOpt[JsObject].flatMap(_ str "access_token") match {
            case Some(token) =>
              tmpToken = Secret(token)
              funit
            case _ => fufail(s"twitch.renewToken ${lila.log.http(res.status, res.body)}")
          }
        case res => fufail(s"twitch.renewToken ${lila.log.http(res.status, res.body)}")
      }
}
