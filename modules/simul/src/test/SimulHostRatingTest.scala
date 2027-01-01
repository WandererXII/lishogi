package lila.simul

import org.specs2.mutable.Specification

import shogi.variant.Minishogi
import shogi.variant.Standard
import shogi.variant.Variant

import lila.rating.Glicko
import lila.rating.Perf
import lila.user.Perfs
import lila.user.User

class SimulHostRatingTest extends Specification {

  private def perf(rating: Double, deviation: Double) =
    Perf.default.copy(glicko = Glicko(rating, deviation, 0.06), nb = 20)

  private val host = User(
    id = "host",
    username = "host",
    perfs = Perfs.default.copy(
      realTime = perf(1800, 60),
      minishogi = perf(1900, 200),
    ),
    count = lila.user.Count.default,
    enabled = true,
    roles = Nil,
    playTime = None,
    title = None,
    createdAt = nowInstant,
    seenAt = None,
    kid = false,
    lang = None,
    plan = lila.user.Plan.empty,
  )

  private def make(variants: List[Variant]) =
    Simul.make(
      host = host,
      name = "host",
      clock = SimulClock(lila.game.clock.Clock.Config(300, 0, 0, 0), 0),
      variants = variants,
      position = None,
      color = "random",
      proMode = false,
      text = "",
      estimatedStartAt = None,
      team = None,
    )

  "simul host rating" should {
    "be stable when established" in {
      val simul = make(List(Standard))
      simul.hostRating must_== 1800
      simul.hostStableRating must_== Some(1800)
    }
    "not be stable when provisional" in {
      val simul = make(List(Standard, Minishogi))
      simul.hostRating must_== 1900
      simul.hostStableRating must_== None
    }
    "not be stable in older simuls" in {
      make(List(Standard)).copy(hostProvisional = None).hostStableRating must_== None
    }
  }
}
