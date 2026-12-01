package lila.security

import lila.common.constants.bannedYoutubeIds

final class Spam(
    spamKeywords: () => lila.common.Strings,
) {

  def detect(text: String) = {
    val lower = text.toLowerCase
    bannedYoutubeIds.exists(text.contains) ||
    staticBlacklist.exists(lower.contains) ||
    spamKeywords().value.exists(k => lower.contains(k.toLowerCase))
  }

  private def referBlacklist =
    List(
      /* While links to other chess websites are welcome,
       * refer links grant the referrer money,
       * effectively inducing spam */
      "chess24.com?ref=",
      "chess.com/register?refId=",
      "chess.com/register?ref_id=",
      "decodechess.com/ref/",
    )

  private lazy val staticBlacklist = "chess-bot.com" :: referBlacklist.map(_.toLowerCase)

  def replace(text: String) =
    replacements.foldLeft(text) { case (t, (regex, rep)) =>
      regex.replaceAllIn(t, rep)
    }

  /* Keep the link to the website but remove the referrer ID */
  private val replacements = List(
    """(?i)chess24.com\?ref=\w+""".r           -> "chess24.com",
    """(?i)chess.com/register\?refId=\w+""".r  -> "chess.com",
    """(?i)chess.com/register\?ref_id=\w+""".r -> "chess.com",
    """(?i)\bchess-bot(\.com)?[^\s]*""".r      -> "[redacted]",
  ) ::: bannedYoutubeIds.map { id =>
    id.r -> "7orFjhLkcxA"
  }
}
