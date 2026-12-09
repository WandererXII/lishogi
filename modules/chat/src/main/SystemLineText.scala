package lila.chat

import play.api.i18n.Lang

import lila.i18n.I18nKey
import lila.i18n.{ I18nKeys => trans }

// System lines are stored encoded for the web chat to translate (ui/chat/src/discussion.ts):
// `key:<i18nKey>:<color>:<handicap>[:<extra>...]`, playban warnings `key:<i18nKey>:<username>`,
// optionally prefixed with `[<date> (<n>. move)]`. API clients get them as plain text.
object SystemLineText {

  private val Timestamped = """^(\[.*?\])\s?(key:.*)$""".r

  private val colorKeys = Set(
    "xOffersDraw",
    "xDeclinesDraw",
    "xOffersAdjournment",
    "xDeclinesAdjournment",
    "xOffersResumption",
    "xDeclinesResumption",
    "xGetsMoreTime",
  )

  def apply(text: String)(implicit lang: Lang): String =
    text match {
      case Timestamped(time, rest)     => s"$time ${decode(rest)}"
      case _ if text startsWith "key:" => decode(text)
      case _                           => text
    }

  private def decode(text: String)(implicit lang: Lang): String = {
    val parts    = text.split(':').toList
    val key      = parts.lift(1) getOrElse ""
    val handicap = parts.lift(3) contains "true"
    val name = parts.lift(2).map(_.toLowerCase) flatMap shogi.Color.fromName map colorName(handicap)
    def withColor(k: I18nKey) = name.fold(k.txt())(n => k.txt(n))
    key match {
      case k if colorKeys(k) => withColor(new I18nKey(k)).capitalize
      case "xGetsNbMoreSeconds" =>
        parts
          .lift(4)
          .flatMap(_.toIntOption)
          .fold(withColor(trans.xGetsMoreTime)) { s =>
            trans.xGetsNbMoreSeconds.pluralTxt(s, name getOrElse "", s)
          }
          .capitalize
      case "xPlayedIllegalMove"               => withColor(trans.xPlayedIllegalMove)
      case k if k startsWith "playbanWarning" => new I18nKey(k).txt(parts.lift(2) getOrElse "")
      case k                                  => new I18nKey(k).txt()
    }
  }

  private def colorName(handicap: Boolean)(color: shogi.Color)(implicit lang: Lang): String =
    if (handicap) color.fold(trans.shitate, trans.uwate).txt()
    else color.fold(trans.sente, trans.gote).txt()
}
