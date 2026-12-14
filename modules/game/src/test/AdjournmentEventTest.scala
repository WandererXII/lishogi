package lila.game

import org.specs2.mutable.Specification

import shogi.Gote
import shogi.Sente
import shogi.format.forsyth.Sfen
import shogi.variant.Chushogi

class AdjournmentEventTest extends Specification {

  def make: Game = {
    val sfen = Sfen(s"${Chushogi.initialSfen.truncate.value} 31")
    val pos  = shogi.Position(sfen.some, Chushogi)
    Game
      .make(
        position = pos,
        initialSfen = sfen.some,
        sentePlayer =
          Player.make(Sente, "a", 1500, provisional = false, isBot = false, hasTitle = false),
        gotePlayer =
          Player.make(Gote, "b", 1500, provisional = false, isBot = false, hasTitle = false),
        mode = shogi.Mode.Casual,
        proMode = false,
        source = Source.Friend,
        notationImport = None,
        clock = Some(lila.game.clock.Clock.Config(60 * 30, 0, 0, 0).toClock(pos.color)),
      )
      .sloppy
      .start
  }

  "adjournment offer" should {
    "be allowed in a standalone game" in {
      make.plies must be_>=(20)
      make.playerCanOfferPause(Sente) must beTrue
    }
    "be refused in an arena game" in {
      make.withTournamentId("t").playerCanOfferPause(Sente) must beFalse
    }
    "be allowed in an arrangement game" in {
      make.withTournamentId("t").withArrangementId("a").playerCanOfferPause(Sente) must beTrue
    }
    "be refused in a simul game" in {
      make.withSimulId("s").playerCanOfferPause(Sente) must beFalse
    }
  }
}
