package lila.activity

import org.specs2.mutable.Specification
import reactivemongo.api.bson._

import lila.common.Day

class ActivityDayTest extends Specification {

  private def millis(iso: String) = java.time.Instant.parse(iso).toEpochMilli

  "activity" should {
    val doc = BSONDocument("_id" -> "a", "u" -> "u", "d" -> 2129, "a" -> 3)
    "keep its day" in {
      val activity = BSONHandlers.activityHandler.read(doc)
      activity.day must_== Day(2129)
      activity.patron.map(_.months) must beSome(3)
      activity.date.toEpochMilli must_== millis("2026-07-01T00:00:00Z")
      activity.interval.start.toEpochMilli must_== millis("2026-07-01T00:00:00Z")
      activity.interval.end.toEpochMilli must_== millis("2026-07-02T00:00:00Z")
    }
    "store its day and expiration" in {
      val written = BSONHandlers.activityHandler.write(BSONHandlers.activityHandler.read(doc))
      written.get("d") must beSome(BSONInteger(2129): BSONValue)
      written.get("x") must beSome(BSONDateTime(millis("2026-08-01T00:00:00Z")): BSONValue)
    }
  }
}
