package lila.simul

import play.api.libs.json._

import lila.game.Game
import lila.game.Pov
import lila.room.RoomSocket.{ Protocol => RP, _ }
import lila.socket.RemoteSocket.{ Protocol => P, _ }
import lila.socket.Socket.makeMessage

final private class SimulSocket(
    repo: SimulRepo,
    jsonView: JsonView,
    remoteSocketApi: lila.socket.RemoteSocket,
    chat: lila.chat.ChatApi,
)(implicit
    ec: scala.concurrent.ExecutionContext,
) {

  def hostIsOn(simulId: Simul.ID, gameId: Game.ID): Unit =
    rooms.tell(simulId, NotifyVersion("hostGame", gameId))

  // snapshots are built asynchronously, so drop one that completes after a newer one was requested
  private val reloadSeq     = new java.util.concurrent.atomic.AtomicLong
  private val latestReloads = new java.util.concurrent.ConcurrentHashMap[Simul.ID, Long]

  def reload(simulId: Simul.ID): Unit = {
    val seq = reloadSeq.incrementAndGet()
    latestReloads.put(simulId, seq)
    repo find simulId flatMap { _ ?? { jsonView(_, none) dmap some } } foreach { obj =>
      if (latestReloads.remove(simulId, seq))
        obj foreach { o => rooms.tell(simulId, NotifyVersion("reload", o)) }
    }
  }

  // open pages reload in full, as the side panel and team are server-rendered
  def edited(simulId: Simul.ID): Unit =
    rooms.tell(simulId, NotifyVersion("edited", Json.obj()))

  def aborted(simulId: Simul.ID): Unit =
    rooms.tell(simulId, NotifyVersion("aborted", Json.obj()))

  def startSimul(simul: Simul, firstGame: Game): Unit =
    firstGame.playerByUserId(simul.hostId) foreach { player =>
      redirectPlayer(simul, Pov(firstGame, player))
    }

  def startGame(simul: Simul, game: Game): Unit =
    game.playerByUserId(simul.hostId) foreach { opponent =>
      redirectPlayer(simul, Pov(game, !opponent.color))
    }

  private def redirectPlayer(simul: Simul, pov: Pov): Unit =
    pov.player.userId foreach { userId =>
      send(RP.Out.tellRoomUser(RoomId(simul.id), userId, makeMessage("redirect", pov.fullId)))
    }

  lazy val rooms = makeRoomMap(send)

  subscribeChat(rooms, _.Simul)

  private lazy val handler: Handler =
    roomHandler(
      rooms,
      chat,
      logger,
      roomId => _.Simul(roomId.value).some,
      chatBusChan = _.Simul,
      localTimeout = Some { (roomId, modId, _) =>
        repo.hostId(roomId.value).map(_ has modId)
      },
    )

  private lazy val send: String => Unit = remoteSocketApi.makeSender("simul-out").apply _

  remoteSocketApi.subscribe("simul-in", RP.In.reader)(
    handler orElse remoteSocketApi.baseHandler,
  ) >>- send(P.Out.boot)
}
