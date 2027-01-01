package lila.tournament

import java.time.Instant
import java.time.temporal.ChronoUnit

import org.specs2.mutable.Specification

import lila.user.User

class TournamentFormTest extends Specification {

  def user(name: String, roles: List[String] = Nil) = User(
    id = User.normalize(name),
    username = name,
    perfs = lila.user.Perfs.default,
    count = lila.user.Count.default,
    enabled = true,
    roles = roles,
    playTime = None,
    createdAt = nowInstant,
    seenAt = None,
    kid = false,
    lang = None,
    plan = lila.user.Plan.empty,
  )

  val forms = new TournamentForm

  val base = Map(
    "format"                          -> "arena",
    "timeControlSetup.timeControl"    -> "1",
    "timeControlSetup.clockTime"      -> "5.0",
    "timeControlSetup.clockIncrement" -> "0",
    "timeControlSetup.clockByoyomi"   -> "10",
    "timeControlSetup.periods"        -> "1",
    "timeControlSetup.daysPerTurn"    -> "1",
    "minutes"                         -> "60",
    "variant"                         -> "1",
  )

  "create form" should {
    "accept the prefilled name of a user with _" in {
      val u    = user("foo_bar")
      val name = forms.create(u)("name").value
      name must beSome("foo_bar")
      forms.create(u).bind(base ++ name.map("name" -> _)).errors must beEmpty
    }
    "reject non-listed arena minutes for regular users" in {
      forms.create(user("foo")).bind(base + ("minutes" -> "61")).hasErrors must beTrue
      forms.create(user("foo")).bind(base + ("minutes" -> "45")).hasErrors must beFalse
    }
    "accept custom minutes for managers" in {
      forms
        .create(user("foo", List("ROLE_MANAGE_TOURNAMENT")))
        .bind(base + ("minutes" -> "61"))
        .hasErrors must beFalse
    }
  }

  "icon sanity check" should {
    "drop official icons" in {
      lila.common.String.iconSanityCheck("li-shield") must beNone
      lila.common.String.iconSanityCheck("trophy") must beSome("trophy")
    }
  }

  private val u = user("foo")

  private def robin(status: Status) = {
    val start = nowInstant.minusHours(2).truncatedTo(ChronoUnit.MINUTES).plusMillis(17123)
    val setup = forms
      .create(u)
      .bind(
        base - "minutes" ++ Map(
          "format"     -> "robin",
          "finishDate" -> nowInstant.plusDays(2).toEpochMilli.toString,
        ),
      )
      .fold(e => sys.error(e.errors.toString), identity)
    Tournament
      .make(
        by = Right(u),
        name = "Foo".some,
        format = Format.Robin,
        timeControl = setup.timeControlSetup.convert,
        minutes = 3000,
        variant = shogi.variant.Standard,
        position = None,
        mode = shogi.Mode.Rated,
        proMode = false,
        password = None,
        candidatesOnly = false,
        maxPlayers = None,
        startDate = start,
        berserkable = true,
        streakable = true,
        teamBattle = None,
        description = None,
        icon = None,
        hasChat = true,
      )
      .copy(status = status)
  }

  def bindEdit(tour: Tournament, newStart: Instant) = {
    val f = forms.edit(u, tour)
    f.bind(f.data + ("startDate" -> newStart.toEpochMilli.toString))
      .fold(e => sys.error(e.errors.toString), identity)
  }

  "edit form" should {
    "keep the start date of a started tournament" in {
      val tour = robin(Status.Started)
      val data = bindEdit(tour, nowInstant.plusHours(5))
      data.startDate must beSome(tour.startsAt)
      data.realMinutes must_== tour.minutes
    }
    "allow moving the start date of a created tournament" in {
      val tour  = robin(Status.Created)
      val later = nowInstant.plusHours(5)
      bindEdit(tour, later).startDate.map(_.toEpochMilli) must beSome(later.toEpochMilli)
    }
  }
}
