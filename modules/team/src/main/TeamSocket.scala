package lila.team

import lila.room.RoomSocket.{ Protocol => RP, _ }
import lila.socket.RemoteSocket.{ Protocol => P, _ }
import lila.team.actorApi.ChatKick

final private class TeamSocket(
    remoteSocketApi: lila.socket.RemoteSocket,
    chat: lila.chat.ChatApi,
    api: TeamApi,
    cached: Cached,
)(implicit
    ec: scala.concurrent.ExecutionContext,
) {

  lazy val rooms = makeRoomMap(send)

  subscribeChat(rooms, _.Team)

  // lila-ws then checks the access again when the page reconnects
  lila.common.Bus.subscribeFun("teamChatKick") { case ChatKick(teamId, userIds) =>
    userIds foreach { userId => send(RP.Out.kick(RoomId(teamId), userId)) }
  }

  // lila-ws only checks the access when the page connects
  private lazy val sayHandler: Handler = { case say: RP.In.ChatSay =>
    api.canChat(say.roomId.value, say.userId) foreach { can =>
      if (can) rHandler(say)
    }
  }

  private lazy val rHandler: Handler =
    roomHandler(
      rooms,
      chat,
      logger,
      roomId => _.Team(roomId.value).some,
      localTimeout = Some { (roomId, modId, suspectId) =>
        cached.isLeader(roomId.value, modId) >>& !cached.isLeader(roomId.value, suspectId)
      },
      chatBusChan = _.Team,
    )

  private lazy val send: String => Unit = remoteSocketApi.makeSender("team-out").apply _

  remoteSocketApi.subscribe("team-in", RP.In.reader)(
    sayHandler orElse rHandler orElse remoteSocketApi.baseHandler,
  ) >>- send(P.Out.boot)
}
