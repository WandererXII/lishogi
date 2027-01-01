package lila.app
package templating

import java.time.Instant
import scala.concurrent.duration._

import play.api.i18n.Lang

import org.specs2.mutable.Specification

class DateHelperTest extends Specification {

  import Environment._

  "dates" should {
    "be in English" in {
      showEnglishDate(Instant.parse("2026-07-05T09:30:00Z")) must_== "Jul 5, 2026"
      showEnglishDateTime(Instant.parse("2026-07-05T15:04:05Z")) must_==
        "Jul 5, 2026, 3:04\u202fPM"
    }
    "be ISO with millis for the client" in {
      isoDate(Instant.parse("2026-07-05T09:30:00Z")) must_== "2026-07-05T09:30:00.000Z"
      isoDate(Instant.parse("2024-12-30T12:05:59.120Z")) must_== "2024-12-30T12:05:59.120Z"
    }
  }

  "durations" should {
    def show(lang: String, duration: FiniteDuration) = showPeriod(duration)(Lang(lang))
    val long                                         = 2.days + 3.hours + 4.minutes + 5.seconds

    "drop seconds and empty units" in {
      show("en-US", 59.seconds) must_== "0 minutes"
      show("en-US", 1.day + 1.minute) must_== "1 day and 1 minute"
      show("en-US", long) must_== "2 days, 3 hours and 4 minutes"
    }
    "use the words and plurals of the language" in {
      show("ja-JP", long) must_== "2日3時間4分"
      show("pl-PL", long) must_== "2 dni, 3 godziny i 4 minuty"
      show("ru-RU", long) must_== "2 дня, 3 часа и 4 минуты"
    }
    "fall back to English" in {
      show("vi-VN", long) must_== "2 days, 3 hours and 4 minutes"
    }
  }
}
