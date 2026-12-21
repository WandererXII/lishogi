package lila.api

import org.specs2.mutable.Specification

import lila.common.config.BaseUrl

class ReferrerRedirectTest extends Specification {

  def r = new ReferrerRedirect(BaseUrl("https://lishogi.org"))

  "referrer" should {
    "be valid" in {
      r.valid("/tournament") must beSome("https://lishogi.org/tournament")
      r.valid("/@/neio") must beSome("https://lishogi.org/@/neio")
      r.valid("/@/Neio") must beSome("https://lishogi.org/@/Neio")
      r.valid("//lishogi.org") must beSome("https://lishogi.org/")
      r.valid("//foo.lishogi.org") must beSome("https://foo.lishogi.org/")
      r.valid("https://lishogi.org/tournament") must beSome("https://lishogi.org/tournament")
      r.valid("https://lishogi.org/?a_a=b-b&C[]=#hash") must beSome(
        "https://lishogi.org/?a_a=b-b&C[]=#hash",
      )
    }
    "accept oauth prompt uris" in {
      val plus =
        "/oauth?response_type=code&client_id=app&redirect_uri=http%3A%2F%2Flocalhost%3A8080%2F&code_challenge_method=S256&code_challenge=abc-_x&scope=challenge:read+board:play&state=xyz"
      r.valid(plus) must beSome(s"https://lishogi.org$plus")
      val tilde = "/oauth?scope=challenge%3Aread%20board%3Aplay&state=a~b"
      r.valid(tilde) must beSome(s"https://lishogi.org$tilde")
      r.valid("/oauth?state=a!b*c(d),e;f$g") must beSome
      r.valid("/oauth?state=it's") must beSome
    }
    "be invalid" in {
      r.valid("") must beNone
      r.valid("ftp://lishogi.org/tournament") must beNone
      r.valid("https://evil.com") must beNone
      r.valid("https://evil.com/foo") must beNone
      r.valid("//evil.com") must beNone
      r.valid("//lishogi.org.evil.com") must beNone
      r.valid("/\t/evil.com") must beNone
      r.valid("/ /evil.com") must beNone
      r.valid("http://lishogi.org/") must beNone // downgrade to http
    }
    "be invalid with newly allowed chars" in {
      r.valid("https+x://lishogi.org/") must beNone
      r.valid("//evil.com+lishogi.org") must beNone
      r.valid("//evil.com;lishogi.org") must beNone
      r.valid("//evil.com,lishogi.org") must beNone
      r.valid("//evil.com!lishogi.org") must beNone
      r.valid("//evil.com$lishogi.org") must beNone
      r.valid("//evil.com~lishogi.org") must beNone
      r.valid("//evil.com(lishogi.org)") must beNone
      r.valid("//lishogi.org+@evil.com") must beNone
      r.valid("//lishogi.org;@evil.com") must beNone
      r.valid("https://lishogi.org'@evil.com/") must beNone
      r.valid("/\\evil.com") must beNone
      r.valid("\\\\evil.com") must beNone
      r.valid("//evil.com/.lishogi.org") must beNone
      r.valid("//evil.com?.lishogi.org") must beNone
      r.valid("//evil.com#.lishogi.org") must beNone
    }
  }
}
