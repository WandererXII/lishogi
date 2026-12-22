package lila.app
package templating

import java.text.NumberFormat
import java.util.concurrent.ConcurrentHashMap

import play.api.i18n.Lang

trait NumberHelper { self: I18nHelper =>

  private val formatters = new ConcurrentHashMap[String, NumberFormat]

  private def formatter(implicit lang: Lang): NumberFormat =
    formatters.computeIfAbsent(
      lang.code,
      _ => NumberFormat.getInstance(lang.toLocale),
    )

  implicit final class RichInt(number: Int) {
    def localize(implicit lang: Lang): String = formatter format number
  }

  implicit final class RichLong(number: Long) {
    def localize(implicit lang: Lang): String = formatter format number
  }

  implicit final class RichDouble(number: Double) {
    def localize(implicit lang: Lang): String = formatter format number
  }
}
