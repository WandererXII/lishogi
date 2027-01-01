package lila.common

import java.time.Instant
import java.util.Locale

import org.specs2.mutable.Specification

class LilaTimeTest extends Specification {

  private def at(iso: String): Instant = Instant.parse(iso)
  private def millis(iso: String)      = Instant.parse(iso).toEpochMilli

  private def same(date: Instant, iso: String) = date.toEpochMilli must_== millis(iso)

  "calendar" should {
    "start days and months in UTC" in {
      same(LilaTime.date(2020, 9, 1), "2020-09-01T00:00:00Z")
      same(LilaTime.startOfDay(at("2026-06-30T23:59:59.999Z")), "2026-06-30T00:00:00Z")
      same(LilaTime.startOfMonth(at("2026-06-30T23:59:59.999Z")), "2026-06-01T00:00:00Z")
    }
    "read the day in a zone" in {
      LilaTime.yearMonthDay(at("2026-12-31T23:59:59Z")) must_== ((2026, 12, 31))
      LilaTime.yearMonthDay(at("2026-12-31T15:00:00Z"), LilaTime.tokyo) must_== ((2027, 1, 1))
    }
    "add and subtract" in {
      val date = at("2024-01-31T12:30:00Z")
      same(LilaTime.plusDays(date, 1), "2024-02-01T12:30:00Z")
      same(LilaTime.plusWeeks(date, 2), "2024-02-14T12:30:00Z")
      same(LilaTime.plusMonths(date, 1), "2024-02-29T12:30:00Z")
      same(LilaTime.plusYears(LilaTime.plusMonths(date, 1), 1), "2025-02-28T12:30:00Z")
      same(LilaTime.minusDays(date, 31), "2023-12-31T12:30:00Z")
      same(LilaTime.minusWeeks(date, 1), "2024-01-24T12:30:00Z")
      same(LilaTime.minusMonths(date, 2), "2023-11-30T12:30:00Z")
      same(LilaTime.minusYears(date, 1), "2023-01-31T12:30:00Z")
    }
    "keep the time across clock changes" in {
      same(LilaTime.plusDays(at("2026-03-28T12:00:00Z"), 1), "2026-03-29T12:00:00Z")
      same(LilaTime.plusWeeks(at("2026-10-24T12:00:00Z"), 1), "2026-10-31T12:00:00Z")
    }
    "count calendar days" in {
      def days(from: String, to: String) = LilaTime.daysBetween(at(from), at(to))
      days("2026-07-01T23:59:59Z", "2026-07-02T00:00:00Z") must_== 1
      days("2026-07-01T00:00:00Z", "2026-07-01T23:59:59Z") must_== 0
      days("2026-07-02T00:00:00Z", "2026-07-01T23:59:59Z") must_== -1
    }
    "count elapsed days" in {
      def days(from: String, to: String) = LilaTime.elapsedDays(at(from), at(to))
      days("2026-07-01T23:59:59Z", "2026-07-02T23:59:58Z") must_== 0
      days("2026-07-01T23:59:59Z", "2026-07-02T23:59:59Z") must_== 1
      days("2026-10-24T12:00:00Z", "2026-10-26T11:59:59Z") must_== 1
    }
    "count months, also from the end of a month" in {
      def months(from: String, to: String) = LilaTime.monthsBetween(at(from), at(to))
      months("2026-01-31T12:00:00Z", "2026-02-28T12:00:00Z") must_== 1
      months("2026-01-31T12:00:00Z", "2026-02-28T11:59:59Z") must_== 0
      months("2026-01-31T12:00:00Z", "2026-03-30T12:00:00Z") must_== 1
      months("2026-01-31T12:00:00Z", "2026-03-31T12:00:00Z") must_== 2
      months("2026-01-15T12:00:00Z", "2027-01-15T12:00:00Z") must_== 12
    }
  }

  "now" should {
    "be in millis" in {
      val before = nowMillis
      val now    = nowInstant.toEpochMilli
      now must be_>=(before)
      now must be_<=(nowMillis)
    }
  }

  "formatting" should {
    val date = at("2026-07-05T23:04:05.120Z")
    "be fixed" in {
      LilaTime.formatDay(date) must_== "2026-07-05"
      LilaTime.formatDottedDay(date) must_== "2026.07.05"
      LilaTime.formatDateTime(date) must_== "2026-07-05 23:04:05"
      LilaTime.formatTime(date) must_== "23:04:05"
      LilaTime.formatIso(date) must_== "2026-07-05T23:04:05.120Z"
      LilaTime.formatIso(at("2026-07-05T00:00:00Z")) must_== "2026-07-05T00:00:00.000Z"
      LilaTime.formatIsoOffset(date) must_== "2026-07-05T23:04:05.120+0000"
    }
    "use the locale and zone" in {
      LilaTime.localizedDate(date, Locale.ENGLISH) must_== "Jul 5, 2026"
      LilaTime.localizedDateTime(date, Locale.ENGLISH) must_== "Jul 5, 2026, 11:04\u202fPM"
      LilaTime.localizedDateTime(date, Locale.ENGLISH, LilaTime.tokyo) must_==
        "Jul 6, 2026, 8:04\u202fAM"
      LilaTime.localizedDate(date, Locale.JAPAN) must_== "2026/07/05"
    }
  }

  "parsing" should {
    // also the argument of the study search reset command
    "accept a day" in {
      def parse(str: String) = LilaTime.parseDay(str).map(_.toEpochMilli)
      parse("2026-07-05") must beSome(millis("2026-07-05T00:00:00Z"))
      parse("2026-7-5") must beSome(millis("2026-07-05T00:00:00Z"))
      parse("2024-02-29") must beSome(millis("2024-02-29T00:00:00Z"))
      List("", "reset", "2026-02-29", "2026-02-30", "2026-13-01", "2026-07", "2026-07-05T00:00")
        .flatMap(parse) must beEmpty
    }
    "accept a time with an offset" in {
      def parse(str: String) = LilaTime.parseIsoOffset(str).map(_.toEpochMilli)
      parse("2026-07-05T12:34:56.789Z") must beSome(millis("2026-07-05T12:34:56.789Z"))
      parse("2026-07-05T14:34:56.789+02:00") must beSome(millis("2026-07-05T12:34:56.789Z"))
      List("", "2026-07-05", "2026-02-30T12:34:56.789Z", "2026-07-05T12:34:56.789")
        .flatMap(parse) must beEmpty
    }
  }
}
