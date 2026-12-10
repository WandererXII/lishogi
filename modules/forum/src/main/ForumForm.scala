package lila.forum

import play.api.data.Forms._
import play.api.data._

import lila.common.Form.cleanText

final private[forum] class ForumForm(
    val captcher: lila.hub.actors.Captcher,
)(implicit ec: scala.concurrent.ExecutionContext)
    extends lila.hub.CaptchedForm {

  import ForumForm._

  val postMapping = mapping(
    "text"    -> cleanText(minLength = 3, maxLength = maxTextLength),
    "gameId"  -> text,
    "move"    -> text,
    "modIcon" -> optional(boolean),
  )(PostData.apply)(PostData.unapply)
    .verifying(captchaFailMessage, validateCaptcha _)

  val post = Form(postMapping)

  val postEdit = Form(
    mapping(
      "changes" -> cleanText(minLength = 3, maxLength = maxTextLength),
    )(PostEdit.apply)(PostEdit.unapply),
  )

  def postWithCaptcha = withCaptcha(post)

  val topic = Form(
    mapping(
      "name" -> cleanText(minLength = 3, maxLength = 100),
      "post" -> postMapping,
    )(TopicData.apply)(TopicData.unapply),
  )
}

object ForumForm {

  val maxTextLength = 10000

  case class PostData(
      text: String,
      gameId: String,
      move: String,
      modIcon: Option[Boolean],
  )

  case class TopicData(
      name: String,
      post: PostData,
  ) {

    def looksLikeVenting =
      List(name, post.text) exists { txt =>
        mostlyUpperCase(txt) || ventingRegex.find(txt)
      }
  }

  private def mostlyUpperCase(text: String) =
    text.lengthIs > 5 && {
      import java.lang.Character._
      // true if >2/3 of the latin letters are upper
      (text take 300).foldLeft(0) { (i, c) =>
        getType(c) match {
          case UPPERCASE_LETTER => i + 1
          case LOWERCASE_LETTER => i - 2
          case _                => i
        }
      } > 0
    }

  // whole words, so that "celebrating" or "engineer" don't match
  private val ventingRegex =
    """(?i)(?<![a-z])(cheat(s|ed|er|ers|ing)?|engines?|ratings?|losers?|banned|abort(s|ed|ing)?)(?![a-z])""".r

  case class PostEdit(changes: String)
}
