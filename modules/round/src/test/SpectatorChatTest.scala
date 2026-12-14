package lila.round

import org.specs2.mutable.Specification

import lila.chat.UserLine
import lila.game.Event
import lila.socket.Socket.SocketVersion

class SpectatorChatTest extends Specification {

  def line(name: String) = UserLine(name, None, "hi", troll = false, deleted = false)

  "tellVersion flags" should {
    def ver(e: Event) =
      RoundSocket.Protocol.Out.tellVersion(
        lila.room.RoomSocket.RoomId("abcdefgh"),
        SocketVersion(3),
        e,
      )
    "leave normal lines unflagged" in {
      ver(Event.UserMessage(line("Carol"))) must startWith("r/ver abcdefgh 3 - message")
    }
    "mark troll lines with t" in {
      ver(Event.UserMessage(line("Carol").copy(troll = true))) must startWith(
        "r/ver abcdefgh 3 t message",
      )
    }
  }
}
