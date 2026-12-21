package lila.chat

import org.specs2.mutable.Specification

import shogi.Color

class AnonTrollLinesTest extends Specification {

  val chat = Chat(
    Chat.Id("abcdefgh"),
    List(
      UserLine("alice", None, "hi", troll = false, deleted = false),
      UserLine("troll", None, "bad", troll = true, deleted = false),
      AnonLine(Color.Sente, "anon"),
    ),
  )

  "logged-out viewer" should {
    "not receive troll lines" in {
      val lines = chat.forUser(None).lines
      lines.exists(_.troll) must beFalse
      lines.size must_== 2
      JsonView(chat.forUser(None)).toString must not(contain("\"r\""))
    }
  }
}
