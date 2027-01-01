package lila.common

import org.specs2.mutable.Specification

class TimeIntervalTest extends Specification {

  private def at(hour: Int)                             = LilaTime.date(2026, 7, 5) plusHours hour
  private def interval(a: Int, b: Int)                  = TimeInterval(at(a), at(b))
  private def overlap(a: TimeInterval, b: TimeInterval) = (a overlaps b, b overlaps a)

  "interval" should {
    "not end before it starts" in {
      interval(10, 9) must throwAn[IllegalArgumentException]
      interval(10, 10).start must_== at(10)
    }
    "include its start but not its end" in {
      (9 to 12).toList.filter(h => interval(10, 12) contains at(h)) must_== List(10, 11)
      interval(10, 10) contains at(10) must beFalse
    }
    "overlap" in {
      overlap(interval(10, 12), interval(11, 13)) must_== ((true, true))
      overlap(interval(10, 13), interval(11, 12)) must_== ((true, true))
      overlap(interval(10, 12), interval(10, 12)) must_== ((true, true))
    }
    "not overlap when touching or apart" in {
      overlap(interval(10, 12), interval(12, 13)) must_== ((false, false))
      overlap(interval(10, 12), interval(13, 14)) must_== ((false, false))
    }
    "overlap when empty only strictly inside another" in {
      overlap(interval(11, 11), interval(10, 12)) must_== ((true, true))
      overlap(interval(10, 10), interval(10, 12)) must_== ((false, false))
      overlap(interval(12, 12), interval(10, 12)) must_== ((false, false))
      overlap(interval(10, 10), interval(10, 10)) must_== ((false, false))
    }
    "cover a day in UTC" in {
      TimeInterval.day(at(15)) must_== interval(0, 24)
    }
  }
}
