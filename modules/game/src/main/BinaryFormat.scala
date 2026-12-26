package lila.game

import scala.util.Try

import org.joda.time.DateTime

import shogi.Color
import shogi.Gote
import shogi.Piece
import shogi.PieceMap
import shogi.Position
import shogi.Sente
import shogi.format.forsyth.Sfen
import shogi.format.usi.Usi
import shogi.variant.Variant

import lila.common.Centis
import lila.db.ByteArray
import lila.game.clock.Clock
import lila.game.clock.ClockPlayer
import lila.game.clock.Timestamp
import lila.game.compression.clock.{ Encoder => ClockEncoder }

object BinaryFormat {
  object usi {
    def write(usis: Usis, variant: Variant): ByteArray =
      ByteArray {
        shogi.format.usi.Binary.encode(usis, variant)
      }

    def read(ba: ByteArray, variant: Variant): Usis =
      shogi.format.usi.Binary.decode(ba.value.toList, variant, Game.maxPlies(variant))

  }

  object clockHistory {
    private val logger = lila.log("clockHistory")

    def writeSide(start: Centis, times: Vector[Centis], flagged: Boolean) = {
      val timesToWrite = if (flagged) times.dropRight(1) else times
      ByteArray(ClockEncoder.encode(timesToWrite.view.map(_.centis).to(Array), start.centis))
    }

    def readSide(start: Centis, ba: ByteArray, flagged: Boolean) = {
      val decoded: Vector[Centis] =
        ClockEncoder.decode(ba.value, start.centis).view.map(Centis.apply).to(Vector)
      if (flagged) decoded :+ Centis(0) else decoded
    }

    def read(
        start: Centis,
        bs: ByteArray,
        bg: ByteArray,
        pe: PeriodEntries,
        flagged: Option[Color],
    ) =
      Try {
        ClockHistory(
          readSide(start, bs, flagged has Sente),
          readSide(start, bg, flagged has Gote),
          pe,
        )
      }.fold(
        e => { logger.warn(s"Exception decoding history", e); none },
        some,
      )
  }

  // One byte per move, for games without a real-time clock.
  // Never change the formula, it would change every stored time.
  object corresMoveTimes {

    private val unmeasured = 255
    private val maxCode    = 254
    private val maxSeconds = 30 * 24 * 60 * 60
    private val scale      = 20d
    private val k          = math.log(1 + maxSeconds / scale) / maxCode

    private val decodeTable: Vector[Option[Int]] =
      Vector.tabulate(256) { code =>
        (code != unmeasured) option math.round(scale * (math.exp(code * k) - 1)).toInt
      }

    private def encode(seconds: Double): Byte =
      math.round(math.log(1 + seconds.max(0).min(maxSeconds) / scale) / k).toByte

    def read(ba: ByteArray, plies: Int): Vector[Option[Int]] =
      ba.value.view.take(plies).map(b => decodeTable(toInt(b))).toVector

    def take(ba: ByteArray, plies: Int): ByteArray =
      ByteArray(ba.value.take(plies))

    // `plies` is the number of moves played before this one
    def append(ba: Option[ByteArray], plies: Int, seconds: Double): ByteArray =
      ByteArray(
        ba.fold(Array.empty[Byte])(_.value.take(plies)).padTo(plies, unmeasured.toByte) :+
          encode(seconds),
      )
  }

  case class clock(start: Timestamp) {

    def legacyElapsed(clock: Clock, color: Color) =
      clock.limit - clock.players(color).remaining

    def computeRemaining(config: Clock.Config, legacyElapsed: Centis) =
      config.limit - legacyElapsed

    def write(clock: Clock): ByteArray = {
      Array(writeClockLimit(clock.limitSeconds), clock.incrementSeconds.toByte) ++
        writeSignedInt24(legacyElapsed(clock, Sente).centis) ++
        writeSignedInt24(legacyElapsed(clock, Gote).centis) ++
        clock.timer.fold(Array.empty[Byte])(writeTimer) ++ Array(
          clock.byoyomiSeconds.toByte,
          clock.periodsTotal.toByte,
        )
    }

    def read(
        ba: ByteArray,
        periodEntries: PeriodEntries,
        senteBerserk: Boolean,
        goteBerserk: Boolean,
    ): Color => Clock =
      color => {
        val ia   = ba.value map toInt
        val size = ia.sizeIs

        // ba.size is 8, + 4 if there is a timer, + 2 for byoyomi and periods
        // (byoyomi and periods are missing in games from before 2021-01)
        val timer = {
          if (size >= 12) readTimer(readInt(ia(8), ia(9), ia(10), ia(11)))
          else None
        }

        val byo = {
          if (size == 14) ia(12)
          else if (size == 10) ia(8)
          else 0
        }

        val per = {
          if (size == 14) ia(13)
          else if (size == 10) ia(9)
          else 1
        }

        ia match {
          case Array(b1, b2, b3, b4, b5, b6, b7, b8, _*) => {
            val config      = Clock.Config(readClockLimit(b1), b2, byo, per)
            val legacySente = Centis(readSignedInt24(b3, b4, b5))
            val legacyGote  = Centis(readSignedInt24(b6, b7, b8))
            Clock(
              config = config,
              color = color,
              players = Color.Map(
                ClockPlayer
                  .withConfig(config)
                  .copy(berserk = senteBerserk)
                  .setRemaining(computeRemaining(config, legacySente))
                  .setPeriods(periodEntries(Sente).size atLeast config.initPeriod),
                ClockPlayer
                  .withConfig(config)
                  .copy(berserk = goteBerserk)
                  .setRemaining(computeRemaining(config, legacyGote))
                  .setPeriods(periodEntries(Gote).size atLeast config.initPeriod),
              ),
              timer = timer,
            )
          }
          case _ => sys error s"BinaryFormat.clock.read invalid bytes: ${ba.showBytes}"
        }
      }

    private def writeTimer(timer: Timestamp) = {
      val centis = (timer - start).centis
      /*
       * A zero timer is resolved by `readTimer` as the absence of a timer.
       * As a result, a clock that is started with a timer = 0
       * resolves as a clock that is not started.
       * This can happen when the clock was started at the same time as the game
       * For instance in simuls
       */
      val nonZero = centis atLeast 1
      writeInt(nonZero)
    }

    private def readTimer(l: Int) =
      if (l != 0) Some(start + Centis(l)) else None

    private def writeClockLimit(limit: Int): Byte = {
      // The database expects a byte for a limit, and this is limit / 60.
      // For 0.5+0, this does not give a round number, so there needs to be
      // an alternative way to describe 0.5.
      // The max limit where limit % 60 == 0, returns 180 for limit / 60
      // So, for the limits where limit % 30 == 0, we can use the space
      // from 181-255, where 181 represents 0.25 and 182 represents 0.50...
      (if (limit % 60 == 0) limit / 60 else limit / 15 + 180).toByte
    }

    private def readClockLimit(i: Int) = {
      if (i < 181) i * 60 else (i - 180) * 15
    }
  }

  object clock {
    def apply(start: DateTime) = new clock(Timestamp(start.getMillis))
  }

  object periodEntries {
    private val logger = lila.log("periodEntries")

    def writeSide(v: Vector[Int]): ByteArray = {
      def intToShort(i: Int): Array[Byte] = Array((i >> 8).toByte, i.toByte)
      (v.flatMap(intToShort _)).toArray
    }
    def readSide(ba: ByteArray): Vector[Int] = {
      def backToInt(b: Array[Byte]): Int =
        b map toInt match {
          case Array(b1, b2) => (b1 << 8) + b2
          case _             => 0
        }
      val pairs = ba.value.grouped(2)
      (pairs map (backToInt _)).toVector
    }
    def read(bs: ByteArray, bg: ByteArray) =
      Try {
        PeriodEntries(readSide(bs), readSide(bg))
      }.fold(
        e => { logger.warn(s"Exception decoding period entries", e); none },
        some,
      )
  }

  object pieces {
    def read(
        usis: Usis,
        initialSfen: Option[Sfen],
        variant: Variant,
    ): PieceMap = {
      val init = initialSfen.flatMap { sfen =>
        sfen.toPosition(variant)
      } | Position(variant)
      val mm    = collection.mutable.Map(init.board.pieces.toSeq: _*)
      var color = init.color
      usis.foreach { case usi =>
        usi match {
          case Usi.Move(orig, dest, prom, None) => {
            mm.remove(orig) map { piece =>
              val mp = piece.updateRole(variant.promote).filter(_ => prom).getOrElse(piece)
              mm.update(dest, mp)
              color = !color
            }
          }
          case Usi.Move(orig, dest, prom, Some(ms)) => {
            mm.remove(orig) map { piece =>
              val mp = piece.updateRole(variant.promote).filter(_ => prom).getOrElse(piece)
              mm.update(dest, mp)
              mm remove ms
              color = !color
            }
          }
          case Usi.Drop(role, square) => {
            mm.update(square, Piece(color, role))
            color = !color
          }
        }
      }
      mm.toMap
    }
  }

  @inline private def toInt(b: Byte): Int = b & 0xff

  def writeInt24(int: Int) = {
    val i = if (int < (1 << 24)) int else 0
    Array((i >>> 16).toByte, (i >>> 8).toByte, i.toByte)
  }

  private val int23Max = 1 << 23
  def writeSignedInt24(int: Int) = {
    val i = if (int < 0) int23Max - int else math.min(int, int23Max)
    writeInt24(i)
  }

  def readInt24(b1: Int, b2: Int, b3: Int) = (b1 << 16) | (b2 << 8) | b3

  def readSignedInt24(b1: Int, b2: Int, b3: Int) = {
    val i = readInt24(b1, b2, b3)
    if (i > int23Max) int23Max - i else i
  }

  def writeInt(i: Int) =
    Array(
      (i >>> 24).toByte,
      (i >>> 16).toByte,
      (i >>> 8).toByte,
      i.toByte,
    )

  def readInt(b1: Int, b2: Int, b3: Int, b4: Int) = {
    (b1 << 24) | (b2 << 16) | (b3 << 8) | b4
  }
}
