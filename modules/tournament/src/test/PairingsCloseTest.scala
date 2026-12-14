package lila.tournament
package arena

import org.joda.time.DateTime
import org.specs2.mutable.Specification

import lila.game.clock.Clock

class PairingsCloseTest extends Specification {

  def tour(clock: Clock.Config, minutes: Int = 30, teams: Boolean = false) =
    Tournament.make(
      by = Left("creator"),
      name = Some("Test"),
      format = Format.Arena,
      timeControl = TimeControl.RealTime(clock),
      minutes = minutes,
      variant = shogi.variant.Standard,
      position = None,
      mode = shogi.Mode.Rated,
      proMode = false,
      password = None,
      candidatesOnly = false,
      maxPlayers = None,
      startDate = DateTime.now.minusHours(1),
      berserkable = true,
      streakable = true,
      teamBattle = teams option TeamBattle(Set("ta", "tb"), 5),
      description = None,
      icon = None,
      hasChat = true,
    )

  "pairingsCloseSeconds" should {
    "use half the estimated game time, between 30 and 180 s" in {
      tour(Clock.Config(180, 0, 0, 0)).pairingsCloseSeconds === 90
      tour(Clock.Config(600, 0, 0, 0)).pairingsCloseSeconds === 180
      tour(Clock.Config(30, 0, 0, 0)).pairingsCloseSeconds === 30
    }
    "count byoyomi and increment" in {
      tour(Clock.Config(0, 0, 10, 1)).pairingsCloseSeconds === 125
      tour(Clock.Config(0, 0, 3, 1)).pairingsCloseSeconds === 37
      tour(Clock.Config(0, 2, 0, 0)).pairingsCloseSeconds === 60
    }
    "close 0+10 byoyomi pairings 100 s before the end" in {
      val t = tour(Clock.Config(0, 0, 10, 1))
      t.copy(startsAt = DateTime.now.minusMinutes(30).plusSeconds(100)).pairingsClosed must beTrue
      t.copy(startsAt = DateTime.now.minusMinutes(30).plusSeconds(200)).pairingsClosed must beFalse
    }
  }

  def rp(rank: Int, uid: String, team: Option[String]) =
    RankedPlayer(rank, Player(s"p$uid", "tour", uid, None, 1500, provisional = false, team = team))

  def pair(t: Tournament, players: List[RankedPlayer], onlyTwo: Boolean) =
    AntmaPairing(
      PairingSystem.Data(t, Pairing.LastOpponents(Map.empty), Map.empty, onlyTwo),
      players,
    )

  "AntmaPairing with only two active players" should {
    val clock = Clock.Config(180, 0, 0, 0)
    "not pair teammates in a team battle" in {
      pair(
        tour(clock, teams = true),
        List(rp(1, "a", Some("ta")), rp(2, "b", Some("ta"))),
        onlyTwo = true,
      ) must beEmpty
    }
    "pair players of different teams" in {
      pair(
        tour(clock, teams = true),
        List(rp(1, "a", Some("ta")), rp(2, "b", Some("tb"))),
        onlyTwo = true,
      ) must haveSize(1)
    }
    "pair anyone outside team battles, even rematches" in {
      AntmaPairing(
        PairingSystem.Data(
          tour(clock),
          Pairing.LastOpponents(Map("a" -> "b")),
          Map.empty,
          onlyTwoActivePlayers = true,
        ),
        List(rp(1, "a", None), rp(2, "b", None)),
      ) must haveSize(1)
    }
  }
}
