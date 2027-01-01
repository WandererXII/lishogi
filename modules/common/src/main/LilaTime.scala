package lila.common

import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.time.format.ResolverStyle
import java.time.format.SignStyle
import java.time.temporal.ChronoField._
import java.time.temporal.ChronoUnit
import java.util.Locale
import scala.util.Try

// Everything that depends on a calendar or a time zone, so nothing depends on the server settings
object LilaTime {

  type Zone = ZoneId

  val zone: Zone  = ZoneOffset.UTC
  val tokyo: Zone = ZoneId.of("Asia/Tokyo")

  private def local(date: Instant) = date atZone zone

  def date(year: Int, month: Int, day: Int): Instant = startOf(LocalDate.of(year, month, day))

  private def startOf(day: LocalDate): Instant = day.atStartOfDay(zone).toInstant

  def startOfDay(date: Instant): Instant   = startOf(local(date).toLocalDate)
  def startOfMonth(date: Instant): Instant = startOf(local(date).toLocalDate withDayOfMonth 1)

  def yearMonthDay(date: Instant, in: Zone = zone): (Int, Int, Int) = {
    val d = date atZone in
    (d.getYear, d.getMonthValue, d.getDayOfMonth)
  }

  def plusDays(date: Instant, days: Int): Instant   = local(date).plusDays(days.toLong).toInstant
  def plusWeeks(date: Instant, weeks: Int): Instant = local(date).plusWeeks(weeks.toLong).toInstant
  def plusMonths(date: Instant, months: Int): Instant =
    local(date).plusMonths(months.toLong).toInstant
  def plusYears(date: Instant, years: Int): Instant = local(date).plusYears(years.toLong).toInstant
  def minusDays(date: Instant, days: Int): Instant  = local(date).minusDays(days.toLong).toInstant
  def minusWeeks(date: Instant, weeks: Int): Instant =
    local(date).minusWeeks(weeks.toLong).toInstant
  def minusMonths(date: Instant, months: Int): Instant =
    local(date).minusMonths(months.toLong).toInstant
  def minusYears(date: Instant, years: Int): Instant =
    local(date).minusYears(years.toLong).toInstant

  // calendar days, the time of day doesn't matter
  def daysBetween(from: Instant, to: Instant): Int =
    ChronoUnit.DAYS.between(local(from).toLocalDate, local(to).toLocalDate).toInt

  // full periods of 24 hours
  def elapsedDays(from: Instant, to: Instant): Int =
    ChronoUnit.DAYS.between(from, to).toInt

  // full months, Jan 31 to Feb 28 is one
  def monthsBetween(from: Instant, to: Instant): Int =
    if (to isBefore from) -monthsBetween(to, from)
    else {
      val n = ChronoUnit.MONTHS.between(local(from), local(to)).toInt
      if (plusMonths(from, n + 1) isAfter to) n else n + 1
    }

  // no plus sign for years over 9999, unlike the uuuu pattern
  private def formatter(afterYear: String) =
    new DateTimeFormatterBuilder()
      .appendValue(YEAR, 4, 10, SignStyle.NORMAL)
      .appendPattern(afterYear)
      .toFormatter(Locale.ROOT)
      .withZone(zone)

  private val dayFormatter       = formatter("-MM-dd")
  private val dottedDayFormatter = formatter(".MM.dd")
  private val dateTimeFormatter  = formatter("-MM-dd HH:mm:ss")
  private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT).withZone(zone)
  private val isoFormatter  = formatter("-MM-dd'T'HH:mm:ss.SSSXXX")
  private val isoOffsetFormatter = formatter("-MM-dd'T'HH:mm:ss.SSSZ")

  // 2026-07-05
  def formatDay(date: Instant): String = dayFormatter format date
  // 2026.07.05
  def formatDottedDay(date: Instant): String = dottedDayFormatter format date
  // 2026-07-05 12:34:56
  def formatDateTime(date: Instant): String = dateTimeFormatter format date
  // 12:34:56
  def formatTime(date: Instant): String = timeFormatter format date
  // 2026-07-05T12:34:56.789Z
  def formatIso(date: Instant): String = isoFormatter format date
  // 2026-07-05T12:34:56.789+0000
  def formatIsoOffset(date: Instant): String = isoOffsetFormatter format date

  // Jul 5, 2026
  def localizedDate(date: Instant, locale: Locale): String =
    DateTimeFormatter
      .ofLocalizedDate(FormatStyle.MEDIUM)
      .withLocale(locale)
      .withZone(zone) format date
  // Jul 5, 2026, 12:34 PM
  def localizedDateTime(date: Instant, locale: Locale, in: Zone = zone): String =
    DateTimeFormatter
      .ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
      .withLocale(locale)
      .withZone(in) format date

  private def lenientDay =
    new DateTimeFormatterBuilder().parseCaseInsensitive
      .appendValue(YEAR, 1, 9, SignStyle.NORMAL)
      .appendLiteral('-')
      .appendValue(MONTH_OF_YEAR, 1, 2, SignStyle.NOT_NEGATIVE)
      .appendLiteral('-')
      .appendValue(DAY_OF_MONTH, 1, 2, SignStyle.NOT_NEGATIVE)

  // strict refuses February 30
  private def parser(builder: DateTimeFormatterBuilder) =
    builder.toFormatter(Locale.ROOT).withResolverStyle(ResolverStyle.STRICT)

  private val dayParser = parser(lenientDay)

  private val isoOffsetParsers = List("+HH:MM:ss", "+HHMMss", "+HH") map { offset =>
    parser {
      lenientDay
        .appendLiteral('T')
        .appendValue(HOUR_OF_DAY, 1, 2, SignStyle.NOT_NEGATIVE)
        .appendLiteral(':')
        .appendValue(MINUTE_OF_HOUR, 1, 2, SignStyle.NOT_NEGATIVE)
        .appendLiteral(':')
        .appendValue(SECOND_OF_MINUTE, 1, 2, SignStyle.NOT_NEGATIVE)
        .appendLiteral('.')
        .appendFraction(NANO_OF_SECOND, 1, 3, false)
        .appendOffset(offset, "Z")
    }
  }

  // refuses years that don't fit in epoch millis, which can't be stored
  private def tryParse(parse: => Instant): Option[Instant] =
    Try(Instant.ofEpochMilli(parse.toEpochMilli)).toOption

  // start of the day, also accepts 2026-7-5
  def parseDay(str: String): Option[Instant] =
    tryParse(startOf(LocalDate.parse(str, dayParser)))

  // the offset is required, in any style: Z, +00, +0000, +00:00
  def parseIsoOffset(str: String): Option[Instant] =
    isoOffsetParsers.view.flatMap { parser =>
      tryParse(OffsetDateTime.parse(str, parser).toInstant)
    }.headOption
}
