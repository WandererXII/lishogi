package lila.room

import org.specs2.mutable.Specification

import lila.socket.RemoteSocket.Protocol.RawMsg
import lila.socket.Socket.SocketVersion

class VersionsReaderTest extends Specification {

  import RoomSocket.Protocol.In._

  def read(args: String) = reader(RawMsg(s"room/versions $args"))

  "room/versions reader" should {
    "read well-formed entries" in {
      read("abcdefgh:12,team-slug:3") must beLike { case Some(SetVersions(v)) =>
        v.toList must_== List("abcdefgh" -> SocketVersion(12), "team-slug" -> SocketVersion(3))
      }
    }
    "skip malformed entries and keep the others" in {
      read("aaaaaaaa:1,bad,x:y:2,cccccccc:nope,,dddddddd:99999999999,eeeeeeee:4") must beLike {
        case Some(SetVersions(v)) =>
          v.toList must_== List("aaaaaaaa" -> SocketVersion(1), "eeeeeeee" -> SocketVersion(4))
      }
    }
    "read empty list" in {
      read("-") must beLike { case Some(SetVersions(v)) => v must beEmpty }
    }
  }
}
