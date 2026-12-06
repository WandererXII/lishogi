package lila.playban

import scala.math.log10
import scala.math.sqrt

import lila.game.Game

case class RageSit(counter: Int) extends AnyVal {
  def isBad      = counter <= -40
  def isVeryBad  = counter <= -80
  def isTerrible = counter <= -160

  def goneWeight: Float =
    if (!isBad) 1f
    else (1 - 0.7 * sqrt(log10((-(counter / 10) - 3).toDouble))).toFloat atLeast 0.1f

  def counterView = counter / 10
}

object RageSit {
  val empty = RageSit(0)

  sealed trait Update
  case object Reset      extends Update
  case class Inc(v: Int) extends Update

  // Lowers the counter of a player who rage-quit, sat or sit-resigned.
  // Material balance is not used: in shogi captured pieces go to hand,
  // handicaps start unbalanced and a mated side is often ahead in material.
  def rageInc(game: Game) =
    Inc {
      if (game.isVeryVeryFast || game.isVeryFast) -5
      else if (game.isFast) -10
      else -15
    }

  def redeem(game: Game): Inc =
    Inc {
      if (game.isVeryVeryFast) 0
      else if (game.isVeryFast) scala.util.Random.nextInt(2)
      else if (game.isFast) 1
      else 2
    }
}

case class SittingDetected(game: Game, userId: String)
