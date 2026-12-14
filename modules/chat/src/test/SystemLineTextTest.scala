package lila.chat

import play.api.i18n.Lang
import play.api.libs.json._

import org.specs2.mutable.Specification

import shogi.Color

class SystemLineTextTest extends Specification {

  implicit val lang: Lang = lila.i18n.defaultLang

  "SystemLineText" should {
    "decode plain keys" in {
      SystemLineText("key:takebackPropositionSent::") must_== "Takeback sent"
    }
    "decode color keys" in {
      SystemLineText("key:xOffersDraw:sente:false") must_== "Sente offers draw"
      SystemLineText("key:xDeclinesDraw:gote:true") must_== "Uwate declines draw"
    }
    "keep timestamps" in {
      SystemLineText("[12/7/26 9:15 PM (40. move)]key:xOffersAdjournment:gote:false") must_==
        "[12/7/26 9:15 PM (40. move)] Gote offers adjournment"
    }
    "decode extra" in {
      SystemLineText("key:xGetsNbMoreSeconds:sente:false:15") must_== "Sente gets 15 more seconds"
      SystemLineText("key:xPlayedIllegalMove:gote:false") must_== "Gote played an illegal move"
      SystemLineText("key:playbanWarningAbort:Bob") must startWith("Warning, Bob.")
    }
    "leave other text alone" in {
      SystemLineText("hello: key:x") must_== "hello: key:x"
      SystemLineText("[x] hi") must_== "[x] hi"
    }
  }

  "boardApi" should {
    "decode system lines and include anon lines" in {
      val chat = Chat(
        Chat.Id("abcdefgh"),
        List(
          UserLine(systemUserId, None, "key:drawOfferAccepted::", troll = false, deleted = false),
          UserLine("alice", None, "key:foo", troll = false, deleted = false),
          AnonLine(Color.Gote, "hi"),
        ),
      )
      JsonView.boardApi(chat) must_== Json.arr(
        Json.obj("text" -> "Draw offer accepted", "user" -> "lishogi"),
        Json.obj("text" -> "key:foo", "user"             -> "alice"),
        Json.obj("text" -> "hi", "user"                  -> "Anonymous"),
      )
    }
  }
}
