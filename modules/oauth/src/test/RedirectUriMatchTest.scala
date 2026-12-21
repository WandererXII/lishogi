package lila.oauth

import org.specs2.mutable.Specification

class RedirectUriMatchTest extends Specification {

  import Protocol._

  // what /oauth parses, then what consume reads back from the stored string
  private def stored(raw: String): RedirectUri =
    RedirectUri.unchecked(RedirectUri.from(raw).toOption.get.value.toString)

  private def same(raw: String) = stored(raw).matches(UncheckedRedirectUri(raw))

  "RedirectUri.matches" should {
    "accept the same raw redirect_uri" in {
      same("https://example.com") must beTrue
      same("HTTPS://Example.COM/cb") must beTrue
      same("https://example.com:443/cb") must beTrue
      same("http://localhost:8080") must beTrue
      same("http://localhost:8080/cb") must beTrue
      same("https://example.com/cb?x=1") must beTrue
      same("capacitor://localhost") must beTrue
      same("ionic://localhost/cb") must beTrue
    }
    "reject a different redirect_uri" in {
      stored("https://example.com/cb").matches(
        UncheckedRedirectUri("https://example.com/other"),
      ) must beFalse
      stored("https://example.com/cb").matches(
        UncheckedRedirectUri("https://evil.com/cb"),
      ) must beFalse
      stored("http://localhost:8080").matches(
        UncheckedRedirectUri("http://localhost:8081"),
      ) must beFalse
      stored("https://example.com/cb").matches(
        UncheckedRedirectUri("http://example.com/cb"),
      ) must beFalse
      stored("https://example.com/cb?x=1").matches(
        UncheckedRedirectUri("https://example.com/cb"),
      ) must beFalse
      stored("https://example.com/cb").matches(UncheckedRedirectUri("not a url")) must beFalse
      stored("https://example.com/cb").matches(UncheckedRedirectUri("")) must beFalse
    }
  }
}
