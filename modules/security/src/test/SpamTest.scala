package lila.security

import org.specs2.mutable.Specification

import lila.common.Strings

class SpamTest extends Specification {

  val spam      = new Spam(() => Strings(Nil))
  val spamLower = new Spam(() => Strings(List("buycoins")))
  val spamUpper = new Spam(() => Strings(List("BuyCoins")))
  val foobar    = """foo bar"""
  val _c2       = """https://chess24.com?ref=masterpart"""

  "spam" should {
    "detect" in {
      spam.detect(foobar) must beFalse
      spam.detect(_c2) must beTrue
    }
    "ignore empty keywords" in {
      val iso = lila.common.Iso.strings(",")
      iso.from("").value must beEmpty
      iso.from("foo, ,,bar").value must_== List("foo", "bar")
      new Spam(() => iso.from("")).detect(foobar) must beFalse
      new Spam(() => iso.from("baz, ,")).detect(foobar) must beFalse
    }
    "replace" in {
      spam.replace(foobar) must_== foobar
      spam.replace(_c2) must_== """https://chess24.com"""
    }
  }

  "spam in any case" should {
    "detect keywords in any case" in {
      spamLower.detect("get BUYCOINS now") must beTrue
      spamUpper.detect("get buycoins now") must beTrue
      spamLower.detect("hello") must beFalse
    }
    "detect blacklist in any case" in {
      spamLower.detect("CHESS24.COM?ref=x") must beTrue
      spamLower.detect("visit Chess-Bot.com") must beTrue
    }
    "replace in any case" in {
      spamLower.replace("https://CHESS24.COM?ref=abc") must_== "https://chess24.com"
      spamLower.replace("Chess.com/register?refId=abc") must_== "chess.com"
      spamLower.replace("see Chess-Bot.com/x ok") must_== "see [redacted] ok"
    }
    "youtube ids stay exact-case" in {
      val id = lila.common.constants.bannedYoutubeIds.head
      spamLower.detect(s"x $id") must beTrue
      spamLower.detect(s"x ${id.toLowerCase}") must beFalse
    }
  }
}
