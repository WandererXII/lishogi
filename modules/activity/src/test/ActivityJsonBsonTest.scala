package lila.activity

import play.api.i18n.Lang

import org.joda.time.DateTime
import org.joda.time.Interval
import org.specs2.mutable.Specification
import reactivemongo.api.bson._

import lila.rating.PerfType

class ActivityJsonBsonTest extends Specification {

  import activities._
  import model._

  "games bson" should {
    "drop unknown perf keys instead of merging them into realTime" in {
      val doc = BSONDocument(
        "realTime"  -> BSONDocument("w" -> 1),
        "blitz"     -> BSONDocument("w" -> 2),
        "bullet"    -> BSONDocument("l" -> 3),
        "minishogi" -> BSONDocument("d" -> 1),
      )
      val games = BSONHandlers.gamesHandler.readTry(doc).get
      games.value.keySet must_== Set(PerfType.RealTime, PerfType.Minishogi)
      games.value(PerfType.RealTime) must_== Score(1, 0, 0, Option.empty[RatingProg])
      // round trip
      BSONHandlers.gamesHandler
        .readTry(BSONHandlers.gamesHandler.writeTry(games).get)
        .get must_== games
    }
  }

  "json view" should {
    implicit val lang: Lang = Lang("en")
    val json = new JsonView(
      new lila.tournament.GetTourName((_, _) => None),
      new lila.team.GetTeamName(_ => None),
    )
    val now      = DateTime.now.withTimeAtStartOfDay
    val interval = new Interval(now, now plusDays 1)
    val user = lila.user.User(
      id = "u",
      username = "u",
      perfs = lila.user.Perfs.default,
      count = lila.user.Count.default,
      enabled = true,
      roles = Nil,
      playTime = None,
      createdAt = now,
      seenAt = None,
      kid = false,
      lang = None,
      plan = lila.user.Plan.empty,
    )

    "include storm and signup" in {
      val js = json(ActivityView(interval, storm = Storm(2, 27).some, signup = true), user).await(
        scala.concurrent.duration.Duration(1, "s"),
        "test",
      )
      (js \ "storm" \ "runs").as[Int] must_== 2
      (js \ "storm" \ "score").as[Int] must_== 27
      (js \ "signup").as[Boolean] must beTrue
    }
    "omit signup when false" in {
      val js =
        json(ActivityView(interval), user).await(scala.concurrent.duration.Duration(1, "s"), "test")
      (js \ "signup").toOption must beNone
    }
  }
}
