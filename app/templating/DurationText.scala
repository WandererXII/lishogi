package lila.app
package templating

import scala.concurrent.duration.FiniteDuration

import play.api.i18n.Lang

// "2 days, 3 hours and 4 minutes", seconds are dropped
// Words and plural rules come from Joda-Time (https://www.joda.org/joda-time/), Apache License 2.0
object DurationText {

  def apply(duration: FiniteDuration)(implicit lang: Lang): String = {
    val words = byLanguage.getOrElse(lang.language, english)
    val parts = List(
      duration.toDays   -> words.day,
      duration.toHours   % 24 -> words.hour,
      duration.toMinutes % 60 -> words.minute,
    ).filter(_._1 != 0).map { case (n, forms) => words.count(n, forms) }
    if (parts.isEmpty) words.count(0, words.minute)
    else if (parts.size == 1) parts.head
    else s"${parts.init mkString words.comma}${words.and}${parts.last}"
  }

  // returns the index of the form to use
  private type Plural = Long => Int

  private val simple: Plural = n => if (n == 1) 0 else 1

  private def few(n: Long) = n % 10 >= 2 && n % 10 <= 4 && n % 100 / 10 != 1

  private val slavic: Plural  = n => if (n == 1) 0 else if (few(n)) 1 else 2
  private val russian: Plural = n => if (n % 10 == 1 && n % 100 != 11) 0 else if (few(n)) 1 else 2
  private val slovak: Plural  = n => if (n == 1) 0 else if (n >= 2 && n <= 4) 1 else 2

  // forms are separated by |, a single one is used for every number
  private case class Words(
      and: String,
      day: String,
      hour: String,
      minute: String,
      plural: Plural = simple,
      spaced: Boolean = true,
  ) {
    val comma = if (spaced) ", " else ""
    def count(n: Long, forms: String) = {
      val all = forms split '|'
      s"$n${if (spaced) " " else ""}${all(plural(n) atMost (all.size - 1))}"
    }
  }

  // other languages use English
  private val byLanguage = Map(
    "bg" -> Words(" и ", "ден|дни", "час|часа", "минута|минути"),
    "ca" -> Words(" i ", "dia|dies", "hora|hores", "minut|minuts"),
    "cs" -> Words(" a ", "den|dny|dnů", "hodina|hodiny|hodin", "minuta|minuty|minut", slavic),
    "da" -> Words(" og ", "dag|dage", "time|timer", "minut|minutter"),
    "de" -> Words(" und ", "Tag|Tage", "Stunde|Stunden", "Minute|Minuten"),
    "el" -> Words(" και ", "μέρα|μέρες", "ώρα|ώρες", "λεπτό|λεπτά"),
    "en" -> Words(" and ", "day|days", "hour|hours", "minute|minutes"),
    "es" -> Words(" y ", "día|días", "hora|horas", "minuto|minutos"),
    "eu" -> Words(" eta ", "egun", "ordu", "minuto"),
    "fi" -> Words(" ja ", "päivä|päivää", "tunti|tuntia", "minuutti|minuuttia"),
    "fr" -> Words(" et ", "jour|jours", "heure|heures", "minute|minutes"),
    "ga" -> Words(" agus ", "lá|laethanta", "uair", "nóiméad|miontuairiscí"),
    "he" -> Words(" ו-", "יום|ימים", "שעה|שעות", "דקה|דקות"),
    "hi" -> Words(" और ", "दिन", "घंटा|घंटे", "मिनट"),
    "hu" -> Words(" és ", "nap", "óra", "perc"),
    "id" -> Words(" dan", "hari", "jam", "menit"),
    "it" -> Words(" e ", "giorno|giorni", "ora|ore", "minuto|minuti"),
    "ja" -> Words("", "日", "時間", "分", spaced = false),
    "kk" -> Words(" және ", "күн", "сағат", "минут"),
    "nb" -> Words(" og ", "dag|dager", "time|timer", "minutt|minutter"),
    "nl" -> Words(" en ", "dag|dagen", "uur", "minuut|minuten"),
    "nn" -> Words(" og ", "dag|dagar", "time|timar", "minutt"),
    "pl" -> Words(" i ", "dzień|dni|dni", "godzina|godziny|godzin", "minuta|minuty|minut", slavic),
    "pt" -> Words(" e ", "dia|dias", "hora|horas", "minuto|minutos"),
    "ro" -> Words(" și ", "zi|zile", "oră|ore", "minut|minute"),
    "ru" -> Words(" и ", "день|дня|дней", "час|часа|часов", "минута|минуты|минут", russian),
    "sk" -> Words(" a ", "deň|dni|dní", "hodina|hodiny|hodín", "minúta|minúty|minút", slovak),
    "sq" -> Words(" dhe ", "ditë", "orë", "minutë|minuta"),
    "sv" -> Words(" och ", "dag|dagar", "timme|timmar", "minut|minuter"),
    "tr" -> Words(" ve ", "gün", "saat", "dakika"),
    "uk" -> Words(" и ", "день|дня|днів", "година|годину|годин", "хвилина|хвилини|хвилин", slavic),
    "zh" -> Words("", "天", "小时", "分", spaced = false),
  )

  private val english = byLanguage("en")
}
