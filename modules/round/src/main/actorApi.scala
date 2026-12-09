package lila.round
package actorApi

import scala.concurrent.Promise

import shogi.Color
import shogi.format.usi.Usi

import lila.game.Game.PlayerId
import lila.game.clock.LagMetrics
import lila.socket.Socket.SocketVersion

case class ByePlayer(playerId: PlayerId)
case class GetSocketStatus(promise: Promise[SocketStatus])
case class SocketStatus(
    version: SocketVersion,
    senteOnGame: Boolean,
    senteIsGone: Boolean,
    goteOnGame: Boolean,
    goteIsGone: Boolean,
) {
  def onGame(color: Color)     = color.fold(senteOnGame, goteOnGame)
  def isGone(color: Color)     = color.fold(senteIsGone, goteIsGone)
  def colorsOnGame: Set[Color] = Color.all.filter(onGame).toSet
}
case class RoomCrowd(sente: Boolean, gote: Boolean)
// a bot/board game stream opened or closed; each stream has its own id
case class BotConnected(color: Color, connected: Boolean, streamId: String)
// sent by an open stream every few seconds, so a re-created round duct knows about it
case class BotStillConnected(color: Color, streamId: String)
// published on `RoundWsBoot.chan` when lila-ws restarts and has forgotten the open streams
case object RoundWsBoot {
  val chan = "roundWsBoot"
}

package round {

  case class HumanPlay(
      playerId: PlayerId,
      usi: Usi,
      ply: Int,
      blur: Boolean,
      lagMetrics: LagMetrics = LagMetrics(),
      promise: Option[Promise[Unit]] = None,
  )

  case object AbortForce
  case class ResignForce(playerId: PlayerId)
  case class ResignPaused(playerId: PlayerId)
  case class DrawForce(playerId: PlayerId)
  case class DrawClaim(playerId: PlayerId)
  case class DrawYes(playerId: PlayerId)
  case class DrawNo(playerId: PlayerId)
  case class PauseYes(playerId: PlayerId)
  case class PauseNo(playerId: PlayerId)
  case class ResumeYes(playerId: PlayerId)
  case class ResumeNo(playerId: PlayerId)
  case class TakebackYes(playerId: PlayerId)
  case class TakebackNo(playerId: PlayerId)
  case class Moretime(playerId: PlayerId)
  case object QuietFlag
  case class ClientFlag(color: Color, fromPlayerId: Option[PlayerId])
  case object Abandon
  case class ForecastPlay(lastUsi: Usi)
  case class Cheat(color: Color)
  case class GoBerserk(color: Color, promise: Promise[Boolean])
  case object NoStart
  case object TooManyPlies
}
