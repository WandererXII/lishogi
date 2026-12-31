package lila.tournament

import org.joda.time.DateTime
import org.specs2.mutable.Specification

import lila.tournament.BSONHandlers._

class CoOrganizersTest extends Specification {

  val tour = Tournament
    .make(
      by = Left("owner"),
      name = Some("test"),
      format = Format.Arena,
      timeControl = TimeControl.RealTime(lila.game.clock.Clock.Config(300, 0, 10, 1)),
      minutes = 60,
      variant = shogi.variant.Standard,
      position = None,
      mode = shogi.Mode.Rated,
      proMode = false,
      password = None,
      candidatesOnly = false,
      maxPlayers = None,
      startDate = DateTime.now,
      berserkable = true,
      streakable = true,
      teamBattle = None,
      description = None,
      icon = None,
      hasChat = true,
    )
  val shared = tour.copy(coOrganizers = List("helper"))

  "roles" should {
    "tell the creator from co-organizers" in {
      shared.isOrganizer("owner") must beTrue
      shared.isOrganizer("helper") must beTrue
      shared.isOrganizer("other") must beFalse
      shared.isCreator("helper") must beFalse
      shared.isCoOrganizer("owner") must beFalse
    }
  }

  "editing the list" should {
    val two = tour.copy(coOrganizers = List("a", "b"))
    "add and remove" in {
      two.editCoOrganizers(shown = List("a", "b"), accepted = List("b", "c")) must_==
        List("b", "c")
      two.editCoOrganizers(shown = List("a", "b"), accepted = Nil) must beEmpty
    }
    "not add back who left in the meantime" in {
      two.editCoOrganizers(
        shown = List("a", "b", "left"),
        accepted = List("a", "b", "left", "c"),
      ) must_==
        List("a", "b", "c")
    }
    "keep who was added in the meantime" in {
      two.editCoOrganizers(shown = List("a"), accepted = List("a", "c")) must_==
        List("a", "b", "c")
    }
    "respect the limit" in {
      two
        .editCoOrganizers(shown = Nil, accepted = List.tabulate(20)(i => s"user$i"))
        .size must_== Tournament.maxCoOrganizers
    }
  }

  "storage" should {
    "keep co-organizers" in {
      tournamentHandler.read(tournamentHandler.write(shared)).coOrganizers must_== List("helper")
    }
    "read tournaments without the field" in {
      val doc = tournamentHandler.write(tour)
      doc.contains("coOrganizers") must beFalse
      tournamentHandler.read(doc).coOrganizers must beEmpty
    }
  }

  "user list input" should {
    import TournamentForm.parseUserIds
    "read tags" in {
      parseUserIds("""[{"value":"Foo"},{"value":" bar "},{"value":"foo"}]""") must_==
        List("foo", "bar")
    }
    "read plain names" in {
      parseUserIds("Foo, bar,") must_== List("foo", "bar")
    }
    "read an emptied list" in {
      parseUserIds("") must beEmpty
      parseUserIds("[]") must beEmpty
    }
  }
}
