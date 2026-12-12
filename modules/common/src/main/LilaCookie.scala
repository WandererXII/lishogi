package lila.common

import play.api.mvc._

import lila.common.Random
import lila.common.config.NetDomain

final class LilaCookie(domain: NetDomain, baker: SessionCookieBaker) {

  private val cookieDomain = domain.value.split(":").head

  def makeSessionId(implicit req: RequestHeader) =
    session(LilaCookie.sessionId, Random secureString 22)

  def session(name: String, value: String)(implicit req: RequestHeader): Cookie =
    withSession { s =>
      s + (name -> value)
    }
  def session(kvs: Iterable[(String, String)])(implicit req: RequestHeader): Cookie =
    withSession { s =>
      s ++ kvs
    }

  // adds to the session the response will set (its withSession, or else its session cookie,
  // e.g. the sid from `ensure`, or else the request session) instead of overwriting it
  def addToResultSession(res: Result, kvs: (String, String)*)(implicit req: RequestHeader): Result =
    res.newSession match {
      case Some(s) => res.withSession(s ++ kvs)
      case None =>
        val current = res.newCookies
          .findLast(_.name == baker.COOKIE_NAME)
          .fold(req.session)(c => baker.decodeFromCookie(c.some))
        res.withCookies(cookie(baker.COOKIE_NAME, baker.encode(baker.serialize(current ++ kvs))))
    }

  def newSession(implicit req: RequestHeader): Cookie = withSession(_ => Session.emptyCookie)

  def withSession(op: Session => Session)(implicit req: RequestHeader): Cookie =
    cookie(
      baker.COOKIE_NAME,
      baker.encode(baker.serialize(op(req.session))),
    )

  def cookie(
      name: String,
      value: String,
      maxAge: Option[Int] = None,
      httpOnly: Option[Boolean] = None,
  )(implicit
      req: RequestHeader,
  ): Cookie = {
    Cookie(
      name,
      value,
      maxAge orElse baker.maxAge orElse 86400.some,
      "/",
      cookieDomain.some,
      baker.secure || req.headers.get("X-Forwarded-Proto").contains("https"),
      httpOnly | baker.httpOnly,
      Cookie.SameSite.Lax.some,
    )
  }

  def discard(name: String) =
    DiscardingCookie(name, "/", cookieDomain.some, baker.httpOnly)

  def ensure(req: RequestHeader)(res: Result): Result =
    if (req.session.data.contains(LilaCookie.sessionId)) res
    else res withCookies makeSessionId(req)
}

object LilaCookie {

  val sessionId = "sid"
}
