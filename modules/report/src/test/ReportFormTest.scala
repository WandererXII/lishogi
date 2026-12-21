package lila.report

import scala.concurrent.ExecutionContext.Implicits.global

import play.api.data.validation.Valid

import org.specs2.mutable.Specification

import lila.common.LightUser

class ReportFormTest extends Specification {

  private val form = new ReportForm(null, null, lila.common.config.NetDomain("lishogi.org"))

  private def cheat(text: String) =
    form.cheatLinkConstraint(
      ReportSetup(LightUser("sus", "sus", None, isPatron = false, None), "cheat", text, "", ""),
    ) == Valid

  "cheatLinkConstraint" should {
    "accept game links" in {
      cheat("see https://lishogi.org/abcd1234") must beTrue
      cheat("https://lishogi.org/abcd1234/sente#40 bad") must beTrue
      cheat("https://lishogi.org/abcd1234?x=1") must beTrue
      cheat("lishogi.org/abcd1234wxyz") must beTrue
      cheat("lishogi.org/Abcdefgh.") must beTrue
    }
    "ignore other reasons" in {
      form.cheatLinkConstraint(
        ReportSetup(LightUser("sus", "sus", None, isPatron = false, None), "comm", "x", "", ""),
      ) must_== Valid
    }
  }

  "flag form" should {
    def bind(text: String, resource: String = "game/abcd1234") =
      form.flag.bind(Map("username" -> "someone", "resource" -> resource, "text" -> text))
    "accept 1-2 character lines" in {
      bind("x").hasErrors must beFalse
      bind("ab").hasErrors must beFalse
    }
    "refuse empty and too long text" in {
      bind("").hasErrors must beTrue
      bind("   ").hasErrors must beTrue
      bind("a" * 141).hasErrors must beTrue
      bind("a" * 140).hasErrors must beFalse
    }
    "refuse an oversized resource" in {
      bind("hello", resource = "x" * 1000).hasErrors must beTrue
    }
  }
}
