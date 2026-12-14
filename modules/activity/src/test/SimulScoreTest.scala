package lila.simul

import org.joda.time.DateTime
import org.specs2.mutable.Specification

import shogi.Status

import lila.activity.ActivityView.simulScore
import lila.activity.model.Score

class SimulScoreTest extends Specification {

  private def pairing(user: String, status: Status, wins: Option[Boolean]) =
    SimulPairing(
      SimulPlayer(user, shogi.variant.Standard, 1500, None),
      s"g$user",
      status,
      wins,
      shogi.Sente,
    )

  private val simul = Simul(
    _id = "s1",
    name = "test",
    status = SimulStatus.Started,
    clock = SimulClock(lila.game.clock.Clock.Config(300, 0, 0, 0), 0),
    applicants = Nil,
    pairings = List(
      pairing("a", Status.Mate, Some(true)),    // a beat the host
      pairing("b", Status.Resign, Some(false)), // host won
      pairing("c", Status.Draw, None),
      pairing("d", Status.Aborted, None),
      pairing("e", Status.Started, None),
    ),
    variants = List(shogi.variant.Standard),
    position = None,
    createdAt = DateTime.now,
    hostId = "host",
    hostRating = 1500,
    hostGameId = None,
    startedAt = None,
    finishedAt = None,
    hostSeenAt = None,
    color = None,
    proMode = None,
    text = "",
    team = None,
  )

  "simulScore" should {
    "aggregate for the host, ignoring aborted and ongoing" in {
      simulScore(simul, "host") must_== Score(1, 1, 1, None)
    }
    "be the participant's own result" in {
      simulScore(simul, "a") must_== Score(1, 0, 0, None)
      simulScore(simul, "b") must_== Score(0, 1, 0, None)
      simulScore(simul, "c") must_== Score(0, 0, 1, None)
      simulScore(simul, "d").size must_== 0
      simulScore(simul, "e").size must_== 0
    }
  }
}
