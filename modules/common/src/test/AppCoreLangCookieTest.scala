package lila.common

import play.api.mvc._
import play.api.test.FakeRequest

import org.specs2.mutable.Specification

import lila.common.config.NetDomain

class AppCoreLangCookieTest extends Specification {

  val secret = play.api.http.SecretConfiguration("0123456789abcdef0123456789abcdef0123456789abcdef")
  val baker = new DefaultSessionCookieBaker(
    play.api.http.SessionConfiguration(),
    secret,
    new play.api.libs.crypto.CookieSignerProvider(secret).get,
  )
  val lilaCookie = new LilaCookie(NetDomain("lishogi.org"), baker)
  val encoding   = new DefaultCookieHeaderEncoding()

  // what a browser keeps: the last lila2 Set-Cookie of the response
  def finalSession(res: Result): (Int, Session) = {
    val baked   = res.bakeCookies(encoding, baker, new DefaultFlashCookieBaker())
    val cookies = encoding.decodeSetCookieHeader(baked.header.headers.getOrElse("Set-Cookie", ""))
    val lila2   = cookies.filter(_.name == baker.COOKIE_NAME)
    (lila2.size, baker.decodeFromCookie(lila2.lastOption))
  }

  "first visit with ?lang=" should {
    val req = FakeRequest("GET", "/?lang=ja")
    "keep the sid that ensure added" in {
      val res       = lilaCookie.ensure(req)(Results.Ok("home"))
      val (n, sess) = finalSession(lilaCookie.addToResultSession(res, "lang" -> "ja-JP")(req))
      n must_== 1
      sess.get("lang") must beSome("ja-JP")
      sess.get(LilaCookie.sessionId) must beSome
    }
    "keep a session set with withSession" in {
      val res       = Results.Ok("x").withSession(Session(Map("foo" -> "bar")))
      val (_, sess) = finalSession(lilaCookie.addToResultSession(res, "lang" -> "ja-JP")(req))
      sess.get("lang") must beSome("ja-JP")
      sess.get("foo") must beSome("bar")
    }
    "keep the request session when the response sets none" in {
      val r = FakeRequest("GET", "/?lang=ja").withSession("sid" -> "abc")
      val (n, sess) =
        finalSession(lilaCookie.addToResultSession(Results.Ok("x"), "lang" -> "ja-JP")(r))
      n must_== 1
      sess.data must_== Map("sid" -> "abc", "lang" -> "ja-JP")
    }
  }
}
