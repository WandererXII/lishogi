package lila.streamer

import org.joda.time.DateTime
import org.specs2.mutable.Specification

class StreamingKeepTest extends Specification {

  import Streamer._

  def streamer(id: String, twitch: Option[String], youTube: Option[String], tier: Int = 1) =
    Streamer(
      _id = Id(id),
      listed = Listed(true),
      approval = Approval(
        requested = false,
        granted = true,
        ignored = false,
        tier = tier,
        chatEnabled = true,
        lastGrantedAt = None,
      ),
      picturePath = None,
      name = Name(id),
      headline = None,
      description = None,
      twitch = twitch.map(Twitch.apply),
      youTube = youTube.map(YouTube.apply),
      liveAt = None,
      createdAt = DateTime.now,
      updatedAt = DateTime.now,
    )

  val chan  = "UC" + "a" * 22
  val bob   = streamer("bob", Some("BobT"), Some(chan))
  val alice = streamer("alice", Some("AliceT"), None)

  val prev = LiveStreams(
    List(
      Stream.Twitch.Stream("bobt", "lishogi.org", bob),
      Stream.Twitch.Stream("alicet", "lishogi.org", alice),
      Stream.YouTube.Stream(chan, "lishogi.org", "vid", bob),
    ),
  )

  "keepTwitch" should {
    "keep previous twitch streams of active streamers, refreshed" in {
      val bob2 = bob.copy(approval = bob.approval.copy(tier = 5))
      val kept = Streaming.keepTwitch(prev, List(bob2, alice))
      kept.map(_.streamer.id.value) must_== List("bob", "alice")
      kept.head.streamer.approval.tier must_== 5
    }
    "drop streamers no longer active/listed" in {
      Streaming.keepTwitch(prev, List(alice)).map(_.streamer.id.value) must_== List("alice")
    }
    "drop streamers whose twitch channel changed" in {
      Streaming.keepTwitch(prev, List(bob.copy(twitch = Some(Twitch("Other"))))) must beEmpty
    }
    "ignore youtube streams" in {
      Streaming.keepTwitch(prev, List(bob)).map(_.serviceName) must_== List("twitch")
    }
  }

  "keepYouTube" should {
    val yt = prev.streams.collect { case s: Stream.YouTube.Stream => s }
    "keep youtube streams of active streamers on the same channel" in {
      Streaming.keepYouTube(yt, List(bob, alice)).map(_.videoId) must_== List("vid")
    }
    "drop on channel removal or inactive streamer" in {
      Streaming.keepYouTube(yt, List(bob.copy(youTube = None))) must beEmpty
      Streaming.keepYouTube(yt, List(alice)) must beEmpty
    }
  }

  "YouTube result" should {
    "consider every returned item, not just 5" in {
      val streamers = (1 to 8).toList.map(i => streamer(s"s$i", None, Some("UC" + i.toString * 22)))
      val items = (1 to 8).toList.map { i =>
        Stream.YouTube.Item(
          Stream.YouTube.Id(s"v$i"),
          Stream.YouTube.Snippet("UC" + i.toString * 22, "lishogi.org live", "live"),
        )
      }
      Stream.YouTube.Result(items).streams(Stream.Keyword("lishogi.org"), streamers) must haveSize(
        8,
      )
    }
  }
}
