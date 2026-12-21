package lila.forum

import scala.concurrent.ExecutionContext.Implicits.global

import org.joda.time.DateTime
import org.specs2.mutable.Specification

class ForumPostTest extends Specification {

  private def mkUser(id: String, troll: Boolean = false) = lila.user.User(
    id = id,
    username = id,
    perfs = lila.user.Perfs.default,
    count = lila.user.Count.default,
    enabled = true,
    roles = Nil,
    playTime = None,
    createdAt = DateTime.now,
    seenAt = None,
    kid = false,
    lang = None,
    plan = lila.user.Plan.empty,
    marks =
      if (troll) lila.user.UserMarks(List(lila.user.UserMark.Troll)) else lila.user.UserMarks.empty,
  )
  private val ann   = mkUser("ann")
  private val shade = mkUser("ann", troll = true)
  private val topic = Topic.make("c", "t", "name", "ann", troll = false, hidden = false)
  private def mkPost(troll: Boolean = false) = Post.make(
    topicId = topic.id,
    categId = "c",
    author = None,
    userId = Some("ann"),
    ip = None,
    text = "original",
    number = 1,
    lang = None,
    troll = troll,
    hidden = false,
    modIcon = None,
  )

  private val forms             = new ForumForm(null)
  private def edit(txt: String) = forms.postEdit.bind(Map("changes" -> txt)).value.map(_.changes)

  "edit form" should {
    "clean, refuse blank and long" in {
      edit("   ") must beNone
      edit("  ​ ab ") must beNone
      edit("  abc  ") must_== Some("abc")
      edit("a" * ForumForm.maxTextLength) must beSome
      edit("a" * (ForumForm.maxTextLength + 1)) must beNone
      forms.post
        .bind(Map("text" -> "a" * 10001, "gameId" -> "", "move" -> ""))
        .errors("text") must not(beEmpty)
    }
  }

  "edit window" should {
    "start at creation" in {
      val old =
        mkPost().copy(createdAt = DateTime.now.minusHours(5), updatedAt = Some(DateTime.now))
      old.canStillBeEdited must beFalse
      old.shouldShowEditForm(ann) must beFalse
      mkPost().shouldShowEditForm(ann) must beTrue
      mkPost().shouldShowEditForm(mkUser("bob")) must beFalse
      mkPost().shouldShowEditForm(shade) must beFalse
      mkPost(troll = true).shouldShowEditForm(shade) must beTrue
    }
  }

  "venting" should {
    def venting(s: String) =
      ForumForm.TopicData(s, ForumForm.PostData("some text", "", "", None)).looksLikeVenting
    "match whole words in any case" in {
      List(
        "Cheaters everywhere",
        "cheaters everywhere",
        "Rating question",
        "my rating!",
        "so many CHEATS here",
        "Banned for nothing",
        "engine",
        "Engines",
        "aborted games",
        "将棋engineを使う",
        "anti-cheat",
      ).filterNot(venting) must_== Nil
    }
    "not match words that only contain them" in {
      List(
        "Celebrating 1000 games",
        "engineer",
        "Engineering",
        "closers",
        "abortion",
        "hello there",
      ).filter(venting) must_== Nil
    }
  }
}
