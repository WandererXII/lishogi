package lila.game

import scala.concurrent.Await
import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.duration._

import org.specs2.mutable.Specification

import shogi.Gote
import shogi.Sente
import shogi.format.forsyth.Sfen
import shogi.format.usi.Usi
import shogi.variant.Standard

import lila.common.config.BaseUrl
import lila.game.clock.Clock
import lila.game.clock.LagMetrics
import lila.game.clock.Timestamp
import lila.game.clock.Timestamper

class NotationMoveTimesTest extends Specification {

  class Time(var millis: Long = 1000000L) extends Timestamper {
    def now                        = Timestamp(millis)
    def advance(centis: Int): Unit = millis += centis * 10L
  }

  val dumper = new NotationDump(BaseUrl("http://localhost"), null)

  def make(time: Time, sfen: Option[Sfen]): Game = {
    val pos = shogi.Position(sfen, Standard)
    Game
      .make(
        position = pos,
        clock = Some(Clock.Config(600, 0, 0, 0).toClock(pos.color).copy(timestamper = time)),
        initialSfen = sfen,
        sentePlayer = Player.make(Sente),
        gotePlayer = Player.make(Gote),
        mode = shogi.Mode.Casual,
        proMode = false,
        source = Source.Friend,
        notationImport = None,
      )
      .sloppy
      .start
  }

  // each move is played after `spent` centis
  def play(time: Time, game: Game, moves: (String, Int)*): Game =
    moves.foldLeft(game) { case (g, (m, spent)) =>
      time.advance(spent)
      g.applyGame(g.prepareMove(Usi(m).get, LagMetrics.empty).toOption.get, blur = false).game
    }

  def times(game: Game, csa: Boolean) =
    Await
      .result(
        dumper(game, NotationDump.WithFlags(csa = csa, tags = false)),
        5.seconds,
      )
      .steps
      .map(s => (s.secondsSpent, s.secondsTotal))

  val handicap = Sfen("lnsgkgsn1/1r5b1/ppppppppp/9/9/9/PPPPPPPPP/1B5R1/LNSGKGSNL w - 1").some

  "move times" should {
    "belong to their own move when gote moves first" in {
      val time = new Time
      val g = play(
        time,
        make(time, handicap),
        "3c3d" -> 100,
        "7g7f" -> 100,
        "8c8d" -> 500,
        "2g2f" -> 900,
        "8d8e" -> 1300,
      )
      g.startColor must_== Gote
      val expected = List(
        (Some(0), Some(0)),
        (Some(0), Some(0)),
        (Some(5), Some(5)),
        (Some(9), Some(9)),
        (Some(13), Some(18)),
      )
      times(g, csa = false) must_== expected
      times(g, csa = true) must_== expected
    }

    "be unchanged when sente moves first" in {
      val time = new Time
      val g = play(
        time,
        make(time, None),
        "7g7f" -> 100,
        "3c3d" -> 100,
        "2g2f" -> 500,
        "8c8d" -> 900,
        "2f2e" -> 1300,
      )
      g.startColor must_== Sente
      times(g, csa = false) must_== List(
        (Some(0), Some(0)),
        (Some(0), Some(0)),
        (Some(5), Some(5)),
        (Some(9), Some(9)),
        (Some(13), Some(18)),
      )
    }
  }
}
