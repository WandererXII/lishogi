package lila.coach

import org.specs2.mutable.Specification

class CoachYoutubeTest extends Specification {

  val id            = "wEwoyYp_iw8"
  val out           = List(s"https://www.youtube.com/embed/$id")
  def yt(s: String) = UrlList.youtube(s).map(_.value)

  "youtube video urls" should {
    "parse all documented formats" in {
      yt(s"https://www.youtube.com/watch?v=$id") must_== out
      yt(s"https://youtu.be/$id") must_== out
      yt(s"https://youtu.be/$id?t=42") must_== out
      yt(s"https://www.youtube.com/embed/$id") must_== out
      yt(s"https://www.youtube.com/shorts/$id") must_== out
      yt(s"https://www.youtube.com/watch?feature=share&v=$id") must_== out
      yt(s"https://www.youtube.com/watch?v=$id&list=abc") must_== out
      yt(s"https://m.youtube.com/watch?v=$id") must_== out
    }
    "reject junk" in {
      yt("https://example.com/watch?v=wEwoyYp_iw8") must beEmpty
      yt("https://www.youtube.com/watch?v=short") must beEmpty
      yt(s"""https://www.youtube.com/embed/$id"onload="x""") must_== out
      yt(s"https://www.youtube.com/embed/${id}xx") must beEmpty
    }
    "keep the max of 6" in {
      yt(List.fill(8)(s"https://youtu.be/$id").mkString("\n")) must haveSize(6)
    }
  }

  "youtube channel url" should {
    "accept only http(s) youtube.com" in {
      UrlList.youtubeChannel("https://www.youtube.com/@someone") must beSome
      UrlList.youtubeChannel(" http://youtube.com/channel/UC123 ") must_== Some(
        "http://youtube.com/channel/UC123",
      )
      UrlList.youtubeChannel("https://youtube.com") must beSome
      UrlList.youtubeChannel("https://www.youtube.com") must beSome
      UrlList.youtubeChannel("https://www.youtube.comx") must beNone
      UrlList.youtubeChannel("javascript:alert(1)") must beNone
      UrlList.youtubeChannel("data:text/html,x") must beNone
      UrlList.youtubeChannel("/account/close") must beNone
      UrlList.youtubeChannel("https://evil.com/youtube.com/x") must beNone
      UrlList.youtubeChannel("https://youtube.com.evil.com/x") must beNone
      UrlList.youtubeChannel("https://www.youtube.com/x\"onmouseover=1") must beNone
    }
    "stored bad channel is not rendered" in {
      CoachProfile(youtubeChannel = Some("javascript:alert(1)")).youtubeChannelUrl must beNone
    }
  }
}
