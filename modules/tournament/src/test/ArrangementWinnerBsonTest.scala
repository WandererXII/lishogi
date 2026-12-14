package lila.tournament

import org.specs2.mutable.Specification

import lila.tournament.BSONHandlers._

class ArrangementWinnerBsonTest extends Specification {

  val base = Arrangement(
    id = "arr1",
    tourId = "t1",
    user1 = Arrangement.User("alice", None).some,
    user2 = Arrangement.User("bob", None).some,
    gameId = "g1".some,
    status = shogi.Status.Mate.some,
  )

  def roundTrip(a: Arrangement) =
    arrangementHandler.read(arrangementHandler.write(a))

  "arrangement BSON" should {
    "keep user1 as winner" in {
      val a   = base.copy(winner = "alice".some)
      val doc = arrangementHandler.write(a)
      (doc.getAsOpt[Boolean](Arrangement.BSONFields.winner) must beSome(true)) and
        (roundTrip(a).winner must beSome("alice"))
    }
    "keep user2 as winner" in {
      roundTrip(base.copy(winner = "bob".some)).winner must beSome("bob")
    }
    "keep a draw" in {
      roundTrip(base).winner must beNone
    }
    "keep the winner after a rename" in {
      val a = base.copy(winner = "alice".some)
      roundTrip(
        a.setSettings(Arrangement.Settings("renamed".some, None, None, None, None, None)),
      ).winner must
        beSome("alice")
    }
  }
}
