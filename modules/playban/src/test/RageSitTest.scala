package lila.playban

import org.specs2.mutable.Specification

import shogi.Gote
import shogi.Sente

import lila.game.Game
import lila.game.Player
import lila.game.Source
import lila.game.clock.Clock

class RageSitTest extends Specification {

  private def make(config: Clock.Config): Game = {
    val board = shogi.Position(None, shogi.variant.Standard)
    Game
      .make(
        position = board,
        clock = Some(config.toClock(board.color)),
        initialSfen = None,
        sentePlayer = Player.make(Sente),
        gotePlayer = Player.make(Gote),
        mode = shogi.Mode.Rated,
        proMode = false,
        source = Source.Lobby,
        notationImport = None,
      )
      .sloppy
  }

  "rageInc" should {
    "always lower the counter, by speed" in {
      RageSit.rageInc(make(Clock.Config(60, 0, 0, 0))).v must_== -5
      RageSit.rageInc(make(Clock.Config(180, 0, 0, 0))).v must_== -5
      RageSit.rageInc(make(Clock.Config(420, 0, 0, 0))).v must_== -10
      RageSit.rageInc(make(Clock.Config(1800, 0, 0, 0))).v must_== -15
    }
  }

  "redeem" should {
    def sum(game: Game) = (1 to 1000).map(_ => RageSit.redeem(game).v).sum
    "raise the counter in bullet games, less than blitz" in {
      val bullet = make(Clock.Config(180, 0, 0, 0))
      val blitz  = make(Clock.Config(420, 0, 0, 0))
      bullet.isVeryFast must beTrue
      blitz.isFast must beTrue
      sum(bullet) must beBetween(300, 700)
      (1 to 100).map(_ => RageSit.redeem(bullet).v).toSet must_== Set(0, 1)
      sum(blitz) must_== 1000
    }
  }

  "sit-resign periods check" should {
    "match for a berserked player on a byoyomi clock" in {
      val clock = Clock.Config(300, 0, 10, 1).toClock(Sente).goBerserk(Sente)
      clock.berserked(Sente) must beTrue
      clock.currentClockFor(Sente).periods must_== clock.players(Sente).periodsTotal
      clock.currentClockFor(Sente).periods must_!= clock.periodsTotal
    }
  }
}
