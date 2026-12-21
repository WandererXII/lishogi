package lila.challenge

import org.specs2.mutable.Specification

import shogi.format.forsyth.Sfen

class ChallengeModeTest extends Specification {

  import Challenge.TimeControl

  private val clock  = TimeControl.Clock(lila.game.clock.Clock.Config(300, 0, 10, 1))
  private val corres = TimeControl.Correspondence(2)

  private def make(tc: TimeControl, sfen: Option[String]) =
    Challenge.make(
      id = "normnorm",
      variant = shogi.variant.Standard,
      initialSfen = sfen map Sfen.apply,
      timeControl = tc,
      mode = shogi.Mode.Rated,
      proMode = false,
      color = "random",
      challenger = Challenge.Challenger.Anonymous("a"),
      destUser = None,
      isOpen = false,
    )

  "mode" should {
    val custom  = "lnsgkgsnl/9/ppppppppp/9/9/9/PPPPPPPPP/1B5R1/LNSGKGSNL w - 1".some
    val initial = shogi.variant.Standard.initialSfen.value.some
    "be casual from a custom position" in {
      List(clock, corres, TimeControl.Unlimited).map(make(_, custom).mode.rated) must_==
        List(false, false, false)
    }
    "stay rated otherwise" in {
      (for {
        tc <- List(clock, corres, TimeControl.Unlimited)
        sf <- List(None, initial)
      } yield make(tc, sf).mode.rated).distinct must_== List(true)
    }
  }
}
