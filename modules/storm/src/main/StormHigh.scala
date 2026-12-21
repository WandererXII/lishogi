package lila.storm

import scala.concurrent.ExecutionContext
import scala.concurrent.duration._

import lila.db.dsl._
import lila.memo.CacheApi
import lila.user.User

case class StormHigh(day: Int, week: Int, month: Int, allTime: Int) {

  def update(score: Int) = copy(
    day = day atLeast score,
    week = week atLeast score,
    month = month atLeast score,
    allTime = allTime atLeast score,
  )
}

object StormHigh {
  val default = StormHigh(0, 0, 0, 0)

  sealed abstract class NewHigh(val key: String) {
    val previous: Int
  }
  object NewHigh {
    case class Day(previous: Int)     extends NewHigh("day")
    case class Week(previous: Int)    extends NewHigh("week")
    case class Month(previous: Int)   extends NewHigh("month")
    case class AllTime(previous: Int) extends NewHigh("allTime")
  }
}

final class StormHighApi(coll: Coll, cacheApi: CacheApi)(implicit ctx: ExecutionContext) {

  import StormHigh.NewHigh

  // keyed by day so that cached highs roll over with the day, week and month windows
  def get(userId: User.ID, day: lila.common.Day = lila.common.Day.today): Fu[StormHigh] =
    cache.get(userId -> day.value)

  // `day` must be the one `prev` was read with; the changed high is recomputed on the next read,
  // so that overlapping runs cannot cache a lower value
  def update(
      userId: User.ID,
      day: lila.common.Day,
      prev: StormHigh,
      score: Int,
  ): (StormHigh, Option[NewHigh]) = {
    val newHigh = prev update score
    newHigh -> {
      (newHigh != prev) ?? {
        cache.synchronous().invalidate(userId -> day.value)
        import NewHigh._
        if (newHigh.allTime > prev.allTime) AllTime(prev.allTime).some
        else if (newHigh.month > prev.month) Month(prev.month).some
        else if (newHigh.week > prev.week) Week(prev.week).some
        else Day(prev.day).some
      }
    }
  }

  private val cache = cacheApi[(User.ID, Int), StormHigh](512, "storm.high") {
    _.expireAfterAccess(1 hour).buildAsyncFuture(compute)
  }

  private def compute(key: (User.ID, Int)): Fu[StormHigh] = {
    val (userId, today) = key
    coll
      .aggregateOne() { framework =>
        import framework._
        import StormDay.BSONFields
        def matchSince(daysAgo: Int) =
          Match($doc(BSONFields.day $gte (today - daysAgo)))
        val scoreSort = Sort(Descending(BSONFields.score))
        Match(StormDay.byUser(userId) ++ $doc(BSONFields.day $gt 0 $lte today)) -> List(
          Project($doc(BSONFields.id -> false, BSONFields.day -> true, BSONFields.score -> true)),
          Sort(Descending(BSONFields.day)),
          Facet(
            List(
              "day" -> List(Limit(1), matchSince(0)),
              // rolling periods of 7 and 30 days, including today
              "week"    -> List(matchSince(6), scoreSort, Limit(1)),
              "month"   -> List(matchSince(29), scoreSort, Limit(1)),
              "allTime" -> List(scoreSort, Limit(1)),
            ),
          ),
        )
      }
      .map2 { doc =>
        def readScore(doc: Bdoc, field: String) =
          ~doc
            .getAsOpt[List[Bdoc]](field)
            .flatMap(_.headOption)
            .flatMap(_.getAsOpt[Int](StormDay.BSONFields.score))
        StormHigh(
          day = readScore(doc, "day"),
          week = readScore(doc, "week"),
          month = readScore(doc, "month"),
          allTime = readScore(doc, "allTime"),
        )
      }
      .map(_ | StormHigh.default)
  }
}
