package lila.push

import scala.concurrent.Future
import scala.concurrent.blocking
import scala.concurrent.duration._

import play.api.ConfigLoader
import play.api.libs.json._
import play.api.libs.ws.WSClient

import com.google.auth.oauth2.AccessToken
import com.google.auth.oauth2.GoogleCredentials
import io.methvin.play.autoconfig._

import lila.common.Chronometer
import lila.user.User

final private class FirebasePush(
    credentialsOpt: Option[GoogleCredentials],
    deviceApi: DeviceApi,
    ws: WSClient,
    config: FirebasePush.Config,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    system: akka.actor.ActorSystem,
) {

  private val workQueue =
    new lila.hub.DuctSequencer(maxSize = 512, timeout = 10 seconds, name = "firebasePush")

  def apply(userId: User.ID, data: => PushApi.Data, extra: => Fu[FirebasePush.Extra]): Funit =
    credentialsOpt ?? { creds =>
      deviceApi.findLastManyByUserId("firebase", 3)(userId) flatMap {
        case Nil => funit
        // access token has 1h lifetime and is requested only if expired
        case devices =>
          workQueue {
            Future {
              Chronometer.syncMon(_.blocking time "firebase") {
                blocking {
                  creds.refreshIfExpired()
                  creds.getAccessToken()
                }
              }
            }
          }.chronometer.mon(_.push.googleTokenTime).result zip extra flatMap { case (token, ext) =>
            // TODO http batch request is possible using a multipart/mixed content
            // unfortuntely it doesn't seem easily doable with play WS
            devices.map(send(token, _, data, ext)).sequenceFu.void
          }
      }
    }

  private def send(
      token: AccessToken,
      device: Device,
      data: => PushApi.Data,
      extra: FirebasePush.Extra,
  ): Funit =
    ws.url(config.url)
      .withRequestTimeout(10.seconds)
      .withHttpHeaders(
        "Authorization" -> s"Bearer ${token.getTokenValue}",
        "Accept"        -> "application/json",
        "Content-Type"  -> "application/json; charset=UTF-8",
      )
      .post(
        Json.obj(
          "message" -> (FirebasePush.message(data, extra) + ("token" -> JsString(device._id))),
        ),
      ) flatMap {
      case res if res.status == 200 => funit
      case res if res.status == 404 =>
        logger.info(s"Delete missing firebase device ${device}")
        deviceApi delete device
      case res => fufail(s"[push] firebase: ${res.status}")
    }
}

private object FirebasePush {

  // only for the app
  case class Extra(
      fullId: Option[String] = None,
      round: Option[JsObject] = None,
      badge: Option[Int] = None,
  )

  // firebase and apple refuse more than 4096 bytes, and firebase adds some of its own for apple
  val maxBytes = 3800

  def message(data: PushApi.Data, extra: Extra): JsObject = {
    val full = build(data, extra)
    if (extra.round.isEmpty || Json.toBytes(full).sizeIs <= maxBytes) full
    else build(data, extra.copy(round = None))
  }

  private def build(data: PushApi.Data, extra: Extra): JsObject = {
    // firebase doesn't support nested data object and we only use what is
    // inside userData
    val userData = (data.payload \ "userData").asOpt[JsObject] | JsObject.empty
    val aps = Json
      .obj()
      .add("badge" -> extra.badge)
      .add("content-available" -> extra.round.map(_ => 1)) // wakes up the app to read the round
    Json
      .obj(
        "data" -> transform(
          userData
            .add("fullId" -> extra.fullId.orElse(userData str "fullId"))
            .add("round" -> extra.round.map(Json.stringify))
            .add("iosBadge" -> extra.badge),
        ),
        "notification" -> Json.obj(
          "body"  -> data.body,
          "title" -> data.title,
        ),
        "android" -> Json.obj(
          "notification" -> Json.obj("channel_id" -> data.stacking.androidChannel),
        ),
      )
      .add("apns" -> aps.fields.nonEmpty.option(Json.obj("payload" -> Json.obj("aps" -> aps))))
  }

  // filter out any non string value, otherwise Firebase API silently rejects
  // the request
  private def transform(obj: JsObject): JsObject =
    JsObject(obj.fields.collect {
      case (k, v: JsString) => s"lishogi.$k" -> v
      case (k, v: JsNumber) => s"lishogi.$k" -> JsString(v.toString)
    })

  final class Config(
      val url: String,
      val json: lila.common.config.Secret,
  )
  implicit val configLoader: ConfigLoader[Config] = AutoConfig.loader[Config]
}
