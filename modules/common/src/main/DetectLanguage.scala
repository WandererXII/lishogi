package lila.common

import scala.concurrent.duration._
import scala.math.Ordering.Float.TotalOrdering

import play.api.ConfigLoader
import play.api.i18n.Lang
import play.api.libs.json._
import play.api.libs.ws.WSClient

import io.methvin.play.autoconfig._

import lila.base.LilaException
import lila.common.config.Secret

// http://detectlanguage.com
final class DetectLanguage(
    ws: WSClient,
    config: DetectLanguage.Config,
)(implicit ec: scala.concurrent.ExecutionContext) {

  import DetectLanguage.Detection

  implicit private val DetectionReads: Reads[Detection] = Json.reads[Detection]

  private val messageMaxLength = 2000

  private val defaultLang = Lang("en")

  private val requestTimeout = 3.seconds

  // None if the language can't be reliably detected.
  // Falls back to the default language if the service fails.
  def apply(message: String): Fu[Option[Lang]] =
    detect(message) recover { case e: Exception =>
      logFailure(e)
      defaultLang.some
    }

  // None if the language can't be reliably detected, or if the service fails
  def ifAvailable(message: String): Fu[Option[Lang]] =
    detect(message) recover { case e: Exception =>
      logFailure(e)
      none
    }

  private def logFailure(e: Exception) =
    lila.log("DetectLanguage").warn(e.getMessage, e)

  private def detect(message: String): Fu[Option[Lang]] =
    if (config.key.value.isEmpty) fuccess(defaultLang.some)
    else
      ws.url(config.url)
        .withRequestTimeout(requestTimeout)
        .post(
          Map(
            "key" -> config.key.value,
            "q"   -> message.take(messageMaxLength),
          ),
        ) map { response =>
        (response.json \ "data" \ "detections").asOpt[List[Detection]] match {
          case None =>
            throw LilaException(
              s"Invalid service response ${response.status} ${response.body take 200}",
            )
          case Some(res) =>
            res
              .filter(_.isReliable)
              .sortBy(-_.confidence)
              .headOption map (_.language) flatMap Lang.get
        }
      }
}

object DetectLanguage {

  final class Config(val url: String, val key: Secret)
  implicit val configLoader: ConfigLoader[Config] = AutoConfig.loader[Config]

  final private case class Detection(
      language: String,
      confidence: Float,
      isReliable: Boolean,
  )
}
