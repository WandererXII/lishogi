package lila.common

import play.api.mvc.Headers
import play.api.test.FakeRequest

import org.joda.time.DateTime
import org.specs2.mutable.Specification

class CommonMiscTest extends Specification {

  "cleanText" should {
    val z = "​"
    "remove garbage before trimming" in {
      Form.cleanText.bind(Map("" -> s"$z  Hello $z")) must_== Right("Hello")
      Form.cleanTextFormatter.unbind("k", s"$z  Hello $z") must_== Map("k" -> "Hello")
    }
    "apply min length to the final string" in {
      Form.cleanText(minLength = 3).bind(Map("" -> s"$z ab")) must beLeft
      Form.cleanText(minLength = 3).bind(Map("" -> s"$z abc ")) must_== Right("abc")
    }
  }

  "isFacebookOrTwitterBot" should {
    def req(ua: String) = FakeRequest().withHeaders(Headers("User-Agent" -> ua))
    "match regardless of case" in {
      HTTPRequest.isFacebookOrTwitterBot(req("Twitterbot/1.0")) must beTrue
      HTTPRequest.isFacebookOrTwitterBot(req("facebookexternalhit/1.1")) must beTrue
      HTTPRequest.isFacebookOrTwitterBot(req("Googlebot/2.1")) must beFalse
      HTTPRequest.isFacebookOrTwitterBot(FakeRequest()) must beFalse
    }
  }

  "Holiday" should {
    def at(y: Int, m: Int, d: Int) = Holiday.find(new DateTime(y, m, d, 12, 0))
    "tsukimi 2029" in {
      at(2029, 9, 22) must_== Some(Holiday.Tsukimi)
      at(2029, 9, 2) must_== None
    }
    "setsubun" in {
      at(2029, 2, 2) must_== Some(Holiday.Setsubun)
      at(2029, 2, 3) must_== None
      at(2033, 2, 2) must_== Some(Holiday.Setsubun)
      at(2026, 2, 3) must_== Some(Holiday.Setsubun)
      at(2026, 2, 2) must_== None
    }
  }
}
