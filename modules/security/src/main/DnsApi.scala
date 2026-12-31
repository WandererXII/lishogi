package lila.security

import scala.concurrent.duration._

import play.api.libs.json._
import play.api.libs.ws.WSClient

import reactivemongo.api.bson.BSONHandler

import lila.base.LilaException
import lila.common.Domain
import lila.db.dsl._

final private class DnsApi(
    ws: WSClient,
    config: SecurityConfig.DnsApi,
    mongoCache: lila.memo.MongoCache.Api,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    system: akka.actor.ActorSystem,
) {

  // only valid email domains that are not whitelisted should make it here
  def mx(domain: Domain.Lower): Fu[List[Domain]] =
    failsafe(domain, List(domain.domain)) {
      mxCache get domain
    }

  implicit private val DomainBSONHandler: BSONHandler[Domain] =
    stringAnyValHandler[Domain](_.value, Domain.apply)

  private val mxCache = mongoCache.only[Domain.Lower, List[Domain]](
    "security.mx",
    7 days,
    _.value,
  ) { domain =>
    fetch(domain, "mx")(DnsApi.readMx).monSuccess(_.security.dnsApi.mx)
  }

  private def fetch[A](domain: Domain.Lower, tpe: String)(f: List[JsObject] => A): Fu[A] =
    ws.url(config.url)
      .withQueryStringParameters("name" -> domain.value, "type" -> tpe)
      .withHttpHeaders("Accept" -> "application/dns-json")
      .get() withTimeout config.timeout map {
      case res if res.status == 200 || res.status == 404 =>
        DnsApi.readAnswers(res.json).fold(err => throw LilaException(err), f)
      case res => throw LilaException(s"Status ${res.status}")
    }

  // if the DNS service fails, assume the best
  private def failsafe[A](domain: Domain.Lower, default: => A)(f: => Fu[A]): Fu[A] =
    f recover { case e: Exception =>
      logger.warn(s"DnsApi $domain", e)
      default
    }
}

private object DnsApi {

  // https://www.iana.org/assignments/dns-parameters (RCODEs)
  private val noError  = 0
  private val nxDomain = 3

  // Resolver failures, like SERVFAIL, also come with HTTP status 200.
  // They say nothing about the domain, so they must not be read as "no records".
  def readAnswers(json: JsValue): Either[String, List[JsObject]] =
    (json \ "Status").asOpt[Int] match {
      case Some(`noError` | `nxDomain`) => Right(~(json \ "Answer").asOpt[List[JsObject]])
      case status                       => Left(s"DNS status ${status.fold("missing")(_.toString)}")
    }

  def readMx(answers: List[JsObject]): List[Domain] =
    answers take 20 flatMap { obj =>
      (obj \ "data").asOpt[String].map(_ split ' ') collect { case Array(_, mx) =>
        Domain {
          if (mx endsWith ".") mx.dropRight(1)
          else mx
        }
      }
    }
}
