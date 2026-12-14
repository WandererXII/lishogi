package lila.user

import org.specs2.mutable.Specification

class LinksTest extends Specification {

  def site(url: String) = Links.make(url).headOption.map(_.site)

  import Link.Site._

  "profile links" should {
    "not match on a partial label" in {
      site("https://www.dropbox.com/s/abc") must_== Some(Other("www.dropbox.com"))
      site("netflix.com") must_== Some(Other("netflix.com"))
      site("mvk.com") must_== Some(Other("mvk.com"))
    }
    "match known sites and subdomains" in {
      site("https://x.com/foo") must_== Some(Twitter)
      site("https://www.x.com/foo") must_== Some(Twitter)
      site("https://mobile.twitter.com/foo") must_== Some(Twitter)
      site("twitter.com/foo") must_== Some(Twitter)
      site("https://YouTube.com/c/foo") must_== Some(YouTube)
      site("https://youtube.com:443/c/foo") must_== Some(YouTube)
    }
  }
}
