package lila.history

import java.time.Instant

import play.api.libs.json.Json

import org.specs2.mutable.Specification

import lila.common.LilaTime
import lila.user.User

class HistoryDayTest extends Specification {

  private def at(iso: String): Instant = Instant.parse(iso)

  private def index(from: String, to: String) = LilaTime.daysBetween(at(from), at(to))

  "history index" should {
    "count calendar days since the signup" in {
      index("2025-12-31T23:30:00Z", "2025-12-31T23:59:59.999Z") must_== 0
      index("2025-12-31T23:30:00Z", "2026-01-01T00:00:00Z") must_== 1
      index("2025-12-31T00:10:00Z", "2026-01-01T00:05:00Z") must_== 1
      index("2025-01-01T12:00:00Z", "2026-07-01T12:00:00Z") must_== 546
      index("2024-02-28T22:30:00Z", "2024-03-01T01:00:00Z") must_== 2
    }
    "count days across clock changes" in {
      index("2026-03-28T12:00:00Z", "2026-03-30T00:30:00Z") must_== 2
      index("2026-10-24T12:00:00Z", "2026-10-26T00:30:00Z") must_== 2
      index("2026-10-24T12:00:00Z", "2026-10-25T23:30:00Z") must_== 1
    }
  }

  "rating chart" should {
    "show the day of each rating" in {
      val user = User(
        id = "u",
        username = "u",
        perfs = lila.user.Perfs.default,
        count = lila.user.Count.default,
        enabled = true,
        roles = Nil,
        playTime = None,
        createdAt = at("2025-12-30T23:30:00Z"),
        seenAt = None,
        kid = false,
        lang = None,
        plan = lila.user.Plan.empty,
      )
      Json.toJson(
        RatingChartApi.ratingsMapToJson(user, List(0 -> 1500, 2 -> 1510, 61 -> 1520)),
      ) must_== Json.arr(
        Json.arr(2025, 11, 30, 1500),
        Json.arr(2026, 0, 1, 1510),
        Json.arr(2026, 2, 1, 1520),
      )
    }
  }
}
