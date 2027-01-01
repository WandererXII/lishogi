package lila.app
package templating

import java.time.Instant
import java.util.Locale
import scala.concurrent.duration.FiniteDuration

import play.api.i18n.Lang

import lila.app.ui.ScalatagsTemplate._
import lila.common.LilaTime

trait DateHelper { self: I18nHelper with StringHelper =>

  def showDateTimeZone(date: Instant, zone: LilaTime.Zone)(implicit lang: Lang): String =
    LilaTime.localizedDateTime(date, lang.toLocale, zone)

  def showDateTimeUTC(date: Instant)(implicit lang: Lang): String =
    showDateTimeZone(date, LilaTime.zone)

  def showDate(date: Instant)(implicit lang: Lang): String =
    LilaTime.localizedDate(date, lang.toLocale)

  def showEnglishDate(date: Instant): String =
    LilaTime.localizedDate(date, Locale.ENGLISH)
  def showEnglishDateTime(date: Instant): String =
    LilaTime.localizedDateTime(date, Locale.ENGLISH)

  def semanticDate(date: Instant)(implicit lang: Lang): Frag =
    timeTag(datetimeAttr := isoDate(date))(showDate(date))

  def showPeriod(period: FiniteDuration)(implicit lang: Lang): String = DurationText(period)

  def isoDate(date: Instant): String = LilaTime formatIso date

  private val oneDayMillis = 1000 * 60 * 60 * 24

  def momentFromNow(
      date: Instant,
      alwaysRelative: Boolean = false,
      once: Boolean = false,
  ): Frag = {
    if (!alwaysRelative && (date.toEpochMilli - nowMillis) > oneDayMillis) absClientDateTime(date)
    else timeTag(cls := s"timeago${once ?? " once"}", datetimeAttr := isoDate(date))(nbsp)
  }

  def absClientDateTime(date: Instant): Frag =
    timeTag(cls := "timeago abs", datetimeAttr := isoDate(date))("-")

  def momentFromNowOnce(date: Instant) = momentFromNow(date, once = true)

  def secondsFromNow(seconds: Int, alwaysRelative: Boolean = false) =
    momentFromNow(nowInstant plusSeconds seconds, alwaysRelative)

  def momentFromNowServer(date: Instant): Frag = {
    val (dateSec, nowSec) = (date.toEpochMilli / 1000, nowSeconds)
    val seconds           = (nowSec - dateSec) atLeast 0
    val minutes           = seconds / 60
    val hours             = minutes / 60
    val days              = hours / 24
    val years             = days / 365
    val text =
      if (minutes == 0) "Right now"
      else if (hours == 0) s"${pluralize("minute", minutes.toInt)} ago"
      else if (days == 0) s"${pluralize("hour", hours.toInt)} ago"
      else if (years == 0) s"${pluralize("day", days.toInt)} ago"
      else s"${pluralize("year", years.toInt)} ago"
    timeTag(title := showEnglishDateTime(date))(text)
  }

}
