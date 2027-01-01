package lila.common

import java.time.Instant

// start is inclusive, end is exclusive
case class TimeInterval(start: Instant, end: Instant) {

  require(!end.isBefore(start), s"Interval ends before it starts: $start - $end")

  def contains(date: Instant): Boolean = !date.isBefore(start) && date.isBefore(end)

  // touching intervals do not overlap
  // an empty interval overlaps another one only when strictly inside it
  def overlaps(other: TimeInterval): Boolean =
    start.isBefore(other.end) && other.start.isBefore(end)
}

object TimeInterval {

  def day(date: Instant): TimeInterval = {
    val start = LilaTime.startOfDay(date)
    TimeInterval(start, start plusDays 1)
  }
}
