package lila.tournament

import org.joda.time.DateTime
import org.specs2.mutable.Specification

import lila.user.User

class SpotlightTest extends Specification {

  val hour = 60
  val day  = 24 * hour

  val realTime = TimeControl.RealTime(lila.game.clock.Clock.Config(300, 0, 10, 1))

  val user = User(
    id = "user",
    username = "user",
    perfs = lila.user.Perfs.default,
    count = lila.user.Count.default,
    enabled = true,
    roles = Nil,
    playTime = None,
    kid = false,
    plan = lila.user.Plan.empty,
    createdAt = DateTime.now,
    seenAt = None,
    lang = None,
  )

  // startsIn is in minutes, negative for running tournaments
  def tour(
      format: Format,
      startsIn: Int,
      minutes: Int,
      players: Int,
      timeControl: TimeControl = realTime,
      variant: shogi.variant.Variant = shogi.variant.Standard,
  ) =
    Tournament
      .make(
        by = Left("owner"),
        name = Some("test"),
        format = format,
        timeControl = timeControl,
        minutes = minutes,
        variant = variant,
        position = None,
        mode = shogi.Mode.Rated,
        proMode = false,
        password = None,
        candidatesOnly = false,
        maxPlayers = None,
        startDate = DateTime.now plusMinutes startsIn,
        berserkable = true,
        streakable = true,
        teamBattle = None,
        description = None,
        icon = None,
        hasChat = true,
      )
      .copy(
        nbPlayers = players,
        status = if (startsIn <= 0) Status.Started else Status.Created,
      )

  def arena(startsIn: Int, players: Int, minutes: Int = hour) =
    tour(Format.Arena, startsIn, minutes, players)
  def robin(startsIn: Int, players: Int, minutes: Int = 60 * day) =
    tour(Format.Robin, startsIn, minutes, players)
  def official(
      freq: Schedule.Freq,
      startsIn: Int,
      variant: shogi.variant.Variant = shogi.variant.Standard,
  ) = {
    val at = DateTime.now plusMinutes startsIn
    Schedule(Format.Arena, freq, Schedule.Speed.Fast, variant, at).plan.build
  }

  def hotter(a: Tournament, b: Tournament) = Hotness.score(a) must be_>(Hotness.score(b))
  def shown(t: Tournament)                 = Spotlight.select(List(t), Some(user), 3).nonEmpty

  "hotness" should {
    "prefer a running arena to a big round-robin started long ago" in {
      hotter(arena(-10, players = 2), robin(-14 * day, players = 50))
      hotter(arena(5 * hour, players = 0), robin(-14 * day, players = 50))
    }
    "prefer a round-robin that just started to an old one" in {
      hotter(robin(-hour, players = 5), robin(-7 * day, players = 20))
    }
    "keep running long events above far off ones" in {
      hotter(robin(-7 * day, players = 10), robin(25 * day, players = 10))
    }
    "drop arenas about to end" in {
      hotter(arena(-10, players = 5), arena(-55, players = 5))
      hotter(arena(hour, players = 5), arena(-55, players = 5))
    }
    "treat short round-robins as sessions" in {
      Hotness.isSession(robin(0, players = 4, minutes = 3 * hour)) must beTrue
      Hotness.isSession(robin(0, players = 4, minutes = 3 * day)) must beFalse
      Hotness.isSession(
        tour(Format.Robin, 0, 10 * hour, 4, TimeControl.Correspondence(1)),
      ) must beFalse
    }
    "find dead events" in {
      Hotness.isDead(robin(-2 * day, players = 0)) must beTrue
      Hotness.isDead(robin(-2 * day, players = 1)) must beFalse
      Hotness.isDead(robin(2 * day, players = 0)) must beFalse
    }
  }

  "spotlight" should {
    "announce sessions hours ahead, and long events days ahead" in {
      shown(arena(90, players = 1)) must beTrue
      shown(arena(5 * hour, players = 1)) must beFalse
      shown(arena(5 * hour, players = 4)) must beTrue
      shown(robin(20 * hour, players = 1)) must beTrue
      shown(robin(5 * day, players = 4)) must beTrue
      shown(robin(30 * day, players = 20)) must beFalse
    }
    "show running arenas until it's too late to join" in {
      shown(arena(-40, players = 1)) must beTrue
      shown(arena(-55, players = 10)) must beFalse
    }
    "not show long events for their whole duration" in {
      shown(robin(-12 * hour, players = 1)) must beTrue
      shown(robin(-3 * day, players = 1)) must beFalse
      shown(robin(-3 * day, players = 8)) must beTrue
      shown(robin(-10 * day, players = 8)) must beFalse
      shown(robin(-2 * day, players = 8, minutes = 3 * day)) must beFalse
    }
    "skip private tournaments, and full ones with nothing to watch" in {
      shown(arena(-10, players = 10).copy(password = Some("secret"))) must beFalse
      shown(robin(-day, players = 8).copy(maxPlayers = Some(8))) must beFalse
      shown(arena(-10, players = 8).copy(maxPlayers = Some(8))) must beTrue
    }
    "skip tournaments that ended while cached" in {
      shown(arena(-61, players = 10)) must beFalse
    }
    "only show official and popular tournaments to anons" in {
      val shield  = official(Schedule.Freq.Shield, hour)
      val popular = arena(-10, players = 4)
      val quiet   = arena(-10, players = 3)
      val secret  = popular.copy(password = Some("secret"))
      Spotlight.select(List(quiet, popular, secret, shield), None, 4) must
        contain(exactly(popular, shield))
    }
    "put a running arena above a distant official one" in {
      val yearly  = official(Schedule.Freq.Yearly, 2 * day)
      val running = arena(-10, players = 5)
      Spotlight.select(List(yearly, running), Some(user), 3) must_== List(running, yearly)
    }
    "put variants the user doesn't play last" in {
      val variant  = official(Schedule.Freq.Shield, hour, shogi.variant.Minishogi)
      val standard = official(Schedule.Freq.Shield, day)
      Spotlight.select(List(variant, standard), Some(user), 3) must_== List(standard, variant)
      Spotlight.select(List(variant, standard), None, 3) must_== List(variant, standard)
    }
  }
}
