package lila.game

import org.joda.time.DateTime
import org.specs2.matcher.MatchResult
import org.specs2.mutable.Specification

import shogi.Gote
import shogi.Sente
import shogi.format.forsyth.Sfen
import shogi.format.usi.Usi
import shogi.variant.Standard

import lila.db.ByteArray
import lila.game.clock.LagMetrics

class CorresMoveTimesTest extends Specification {

  import BSONHandlers.gameBSONHandler
  import BinaryFormat.corresMoveTimes

  private val minute = 60
  private val hour   = 60 * minute
  private val day    = 24 * hour

  private def roundTrip(seconds: Double): Option[Int] =
    corresMoveTimes.read(corresMoveTimes.append(None, 0, seconds), 1).head

  "codec" should {
    "round trip within tolerance" in {
      def check(seconds: Int, tolerance: Int): MatchResult[Any] =
        roundTrip(seconds.toDouble).get must beCloseTo(seconds, tolerance)
      check(1, 1)
      check(10, 1)
      check(minute, 3)
      check(5 * minute, 9)
      check(hour, 100)
      check(day, 36 * minute)
      check(7 * day, 4 * hour + 10 * minute)
    }
    "clamp to 0 seconds and 30 days" in {
      roundTrip(0) must beSome(0)
      roundTrip(-5) must beSome(0)
      roundTrip(30d * day) must beSome(30 * day)
      roundTrip(400d * day) must beSome(30 * day)
    }
    "read 255 as unmeasured" in {
      corresMoveTimes.read(ByteArray(Array(255.toByte)), 1) must_== Vector(None)
    }
    "re-encode every code to itself" in {
      (0 to 254).forall { code =>
        val bytes   = ByteArray(Array(code.toByte))
        val seconds = corresMoveTimes.read(bytes, 1).head.get
        corresMoveTimes.append(None, 0, seconds.toDouble) == bytes
      } must beTrue
    }
    // changing these changes all stored times
    "keep the stored values" in {
      val bytes = ByteArray(Array(0, 1, 50, 100, 150, 200, 254).map(_.toByte))
      corresMoveTimes.read(bytes, 7).flatten must_== Vector(0, 1, 183, 2040, 20887, 212161, 2592000)
    }
  }

  private def make(sfen: Option[Sfen] = None): Game =
    Game
      .make(
        position = shogi.Position(sfen, Standard),
        initialSfen = sfen,
        sentePlayer = Player.make(Sente),
        gotePlayer = Player.make(Gote),
        mode = shogi.Mode.Casual,
        proMode = false,
        source = Source.Friend,
        notationImport = None,
        daysPerTurn = Some(3),
      )
      .sloppy
      .start

  private def play(game: Game, move: String, seconds: Int): Game = {
    val waited = game.copy(movedAt = DateTime.now.minusSeconds(seconds))
    waited.applyGame(prepare(waited, move), blur = false).game
  }

  private def prepare(game: Game, move: String) =
    game.prepareMove(Usi(move).get, LagMetrics.empty).toOption.get

  // tells apart the times used below, whatever the rounding
  private def times(game: Game): List[String] =
    game.corresMoveTimes.??(_.toList).map {
      case None                                       => "-"
      case Some(s) if (s - 5 * minute).abs < 15       => "5m"
      case Some(s) if (s - 2 * hour).abs < 5 * minute => "2h"
      case Some(s) if (s - 3 * day).abs < 3 * hour    => "3d"
      case Some(s)                                    => s.toString
    }

  private def opening = play(play(make(), "7g7f", 5 * minute), "3c3d", 2 * hour)

  "game" should {
    "append a time per move" in {
      val game = play(opening, "2g2f", 3 * day)
      times(game) must_== List("5m", "2h", "3d")
      game.moveTimes must beNone
      times(gameBSONHandler.read(gameBSONHandler.write(game))) must_== List("5m", "2h", "3d")
    }
    "drop the last time on takeback" in {
      val game = Rewind(play(opening, "2g2f", 3 * day)).toOption.get.game
      times(game) must_== List("5m", "2h")
      times(play(game, "2g2f", 5 * minute)) must_== List("5m", "2h", "5m")
    }
    "keep times aligned after a sealed move" in {
      val waited = opening.copy(movedAt = DateTime.now.minusDays(3))
      val paused =
        waited.pauseAndSealUsi(Usi("2g2f").get, prepare(waited, "2g2f"), blur = false).game
      paused.playedPlies must_== 2
      times(paused) must_== List("5m", "2h")
      val resumed = paused.resume
      times(resumed) must_== List("5m", "2h", "3d")
      times(play(resumed, "8c8d", 5 * minute)) must_== List("5m", "2h", "3d", "5m")
      // sealed move that was never played
      val unsealed = paused.copy(sealedUsi = None).resume
      times(play(unsealed, "2g2f", 5 * minute)) must_== List("5m", "2h", "5m")
      times(Rewind(unsealed).toOption.get.game) must_== List("5m")
    }
    "pad games that started without times" in {
      val old = opening.copy(binaryCorresMoveTimes = None)
      old.corresMoveTimes must beNone
      val rewinded = Rewind(old).toOption.get.game
      rewinded.corresMoveTimes must beNone
      val next = play(old, "2g2f", 3 * day)
      times(next) must_== List("-", "-", "3d")
      times(play(rewinded, "3c3d", 2 * hour)) must_== List("-", "2h")
    }
    "index from the first move when gote starts" in {
      val sfen = Sfen("lnsgkgsnl/9/ppppppppp/9/9/9/PPPPPPPPP/1B5R1/LNSGKGSNL w - 1")
      val game = play(play(make(Some(sfen)), "3c3d", 5 * minute), "7g7f", 2 * hour)
      game.plies must_== 3
      times(game) must_== List("5m", "2h")
      times(Rewind(game).toOption.get.game) must_== List("5m")
    }
  }
}
