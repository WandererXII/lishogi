package lila.common

import java.time.Instant

// number of days since lishogi
case class Day(value: Int) extends AnyVal {

  def toDate: Instant = Day.genesis plusDays value
}

object Day {

  val genesis = LilaTime.date(2020, 9, 1)

  def today = daysAgo(0)

  def daysAgo(days: Int) =
    Day(LilaTime.daysBetween(genesis, nowInstant minusDays days))

  def recent(nb: Int): List[Day] = (0 until nb).toList map daysAgo

}
