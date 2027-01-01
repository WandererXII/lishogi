package lila.common

import org.specs2.mutable.Specification

class DayTest extends Specification {

  private def millis(iso: String) = java.time.Instant.parse(iso).toEpochMilli
  private def currentDay          = (System.currentTimeMillis / 86400000L).toInt - 18506

  "day" should {
    "start at midnight UTC" in {
      Day(0).toDate.toEpochMilli must_== millis("2020-09-01T00:00:00Z")
      Day(122).toDate.toEpochMilli must_== millis("2021-01-01T00:00:00Z")
      Day(2128).toDate.toEpochMilli must_== millis("2026-06-30T00:00:00Z")
      Day(2129).toDate.toEpochMilli must_== millis("2026-07-01T00:00:00Z")
    }
    "count from the genesis" in {
      val before = currentDay
      val days   = (Day.today.value, Day.daysAgo(3).value + 3, Day.recent(3).map(_.value))
      val after  = currentDay
      // in case midnight passes meanwhile
      List(before, after).map(d => (d, d, List(d, d - 1, d - 2))) must contain(days)
    }
  }
}
