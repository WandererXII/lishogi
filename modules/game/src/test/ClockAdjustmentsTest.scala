package lila.game

import org.specs2.mutable.Specification
import reactivemongo.api.bson._

import shogi.Color
import shogi.Gote
import shogi.Sente
import shogi.Status
import shogi.format.usi.Usi
import shogi.variant.Standard

import lila.common.Centis
import lila.game.Game.{ BSONFields => F }
import lila.game.clock.Clock
import lila.game.clock.LagMetrics
import lila.game.clock.Timestamp
import lila.game.clock.Timestamper

class ClockAdjustmentsTest extends Specification {

  private class Time(var millis: Long = 1000000L) extends Timestamper {
    def now = Timestamp(millis)
  }

  private def opening(time: Time, config: Clock.Config = Clock.Config(300, 0, 0, 0)): Game =
    List("7g7f", "3c3d").foldLeft(
      Game
        .make(
          position = shogi.Position(Standard),
          clock = Some(config.toClock(Sente).copy(timestamper = time)),
          initialSfen = None,
          sentePlayer = Player.make(Sente),
          gotePlayer = Player.make(Gote),
          mode = shogi.Mode.Casual,
          proMode = false,
          source = Source.Friend,
          notationImport = None,
        )
        .sloppy
        .start,
    )(play(time, _, _, 0))

  private def play(time: Time, game: Game, move: String, seconds: Int): Game = {
    time.millis += seconds * 1000L
    val usi = Usi(move).get
    game
      .applyGame(game.prepareMove(usi, LagMetrics.empty).toOption.get, blur = false)
      .game
  }

  private def give(game: Game, color: Color, seconds: Int) =
    game.giveTime(color -> Centis.ofSeconds(seconds)).game

  private def rewind(game: Game) = Rewind(game).toOption.get.game

  private def times(game: Game): List[Int] =
    game.moveTimes.get.toList.take(game.playedPlies).map(_.centis / 100)

  private def adjustments(game: Game) = game.clockHistory.get.adjustments.value

  private def reload(game: Game) =
    BSONHandlers.gameBSONHandler.read(BSONHandlers.gameBSONHandler.write(game))

  "move times" should {
    "ignore time given to the player on turn" in {
      val time = new Time
      val game = play(time, give(opening(time), Sente, 15), "2g2f", 20)
      times(game) must_== List(0, 0, 20)
      times(play(time, game, "8c8d", 4)) must_== List(0, 0, 20, 4)
    }
    "ignore time given to the waiting player, and several gifts" in {
      val time   = new Time
      val gifted = give(give(opening(time), Gote, 15), Gote, 15)
      val game   = play(time, play(time, gifted, "2g2f", 3), "8c8d", 7)
      times(game) must_== List(0, 0, 3, 7)
    }
    "ignore time given to both players at once" in {
      val time = new Time
      val gifted =
        opening(time).giveTime(Sente -> Centis.ofSeconds(120), Gote -> Centis.ofSeconds(60)).game
      times(play(time, play(time, gifted, "2g2f", 3), "8c8d", 7)) must_== List(0, 0, 3, 7)
    }
    "not count the move taken back" in {
      val time = new Time
      val game = rewind(play(time, opening(time), "2g2f", 30))
      times(game) must_== List(0, 0)
      game.clock.get.players(Sente).remaining must_== Centis.ofSeconds(270)
      times(play(time, game, "6g6f", 5)) must_== List(0, 0, 5)
    }
    "not count two moves taken back" in {
      val time   = new Time
      val played = play(time, play(time, opening(time), "2g2f", 30), "8c8d", 20)
      val game   = rewind(rewind(played))
      times(play(time, play(time, game, "6g6f", 5), "4c4d", 6)) must_== List(0, 0, 5, 6)
    }
    "handle the same move taken back twice" in {
      val time  = new Time
      val once  = rewind(play(time, opening(time), "2g2f", 30))
      val twice = rewind(play(time, once, "6g6f", 10))
      times(play(time, twice, "2g2f", 5)) must_== List(0, 0, 5)
    }
    "handle increment with a gift and a takeback" in {
      val time   = new Time
      val config = Clock.Config(300, 10, 0, 0)
      val gifted = give(opening(time, config), Sente, 15)
      val again  = give(rewind(play(time, gifted, "2g2f", 30)), Sente, 15)
      times(play(time, again, "6g6f", 5)) must_== List(0, 0, 5)
    }
    "handle a gift before a takeback by the other player" in {
      val time   = new Time
      val gifted = give(play(time, opening(time), "2g2f", 3), Gote, 15)
      val game   = play(time, rewind(gifted), "6g6f", 5)
      times(play(time, game, "8c8d", 8)) must_== List(0, 0, 5, 8)
    }
    "handle entering byoyomi and leaving it by takeback" in {
      val time    = new Time
      val config  = Clock.Config(10, 0, 10, 3)
      val gifted  = give(opening(time, config), Sente, 5)
      val entered = play(time, gifted, "2g2f", 18)
      entered.clock.get.spentPeriodsOf(Sente) must_== 1
      times(entered) must_== List(0, 0, 18)
      val game = play(time, rewind(entered), "6g6f", 4)
      game.clock.get.spentPeriodsOf(Sente) must_== 0
      times(game) must_== List(0, 0, 4)
    }
    "handle gifts and takebacks in byoyomi" in {
      val time    = new Time
      val config  = Clock.Config(10, 0, 10, 3)
      val entered = play(time, play(time, opening(time, config), "2g2f", 12), "8c8d", 1)
      val gifted  = play(time, give(entered, Sente, 15), "2f2e", 7)
      times(gifted) must_== List(0, 0, 12, 1, 7)
      times(play(time, rewind(gifted), "6g6f", 3)) must_== List(0, 0, 12, 1, 3)
    }
    "count given time when the player resigns or runs out of time" in {
      val time   = new Time
      val gifted = give(opening(time), Sente, 15)
      time.millis += 20 * 1000L
      gifted.finish(Status.Resign, Some(Gote)).moveTimes(Sente).get.last must_==
        Centis.ofSeconds(20)
      time.millis += 295 * 1000L
      gifted.finish(Status.Outoftime, Some(Gote)).moveTimes(Sente).get.last must_==
        Centis.ofSeconds(315)
    }
  }

  "stored adjustments" should {
    "survive the binary round trip" in {
      val a = ClockAdjustments.empty
        .set(Sente, 1, Centis(1500))
        .set(Gote, 1, Centis(-300))
        .set(Gote, 200, Centis(12000))
      ClockAdjustments.fromInts(a.toInts) must_== a
    }
    "be saved with the game, and only when there are some" in {
      val time  = new Time
      val plain = play(time, opening(time), "2g2f", 3)
      BSONHandlers.gameBSONHandler.writeTry(plain).get.contains(F.clockAdjustments) must beFalse
      GameDiff(opening(time), plain)._1.map(_._1) must not(contain(F.clockAdjustments))

      val gifted = play(time, give(opening(time), Sente, 15), "2g2f", 20)
      adjustments(reload(gifted)) must_== adjustments(gifted)
      times(reload(gifted)) must_== List(0, 0, 20)
    }
    "be set and unset by the diff" in {
      val time   = new Time
      val base   = play(time, opening(time), "2g2f", 3)
      val gifted = give(base, Gote, 15)
      GameDiff(base, gifted)._1.toMap.get(F.clockAdjustments) must_==
        Some(BSONArray(BSONInteger(3), BSONInteger(1500)))
      GameDiff(gifted, base)._2.map(_._1) must contain(F.clockAdjustments)
    }
    "be dropped by berserk" in {
      val gifted = give(rewind(opening(new Time)), Sente, 15)
      adjustments(gifted) must not(beEmpty)
      adjustments(gifted.goBerserk(Sente).get.game) must beEmpty
    }
  }
}
