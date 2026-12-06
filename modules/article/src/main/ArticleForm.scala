package lila.article

import play.api.data.Forms._
import play.api.data._

import lila.common.Form._

object ArticleForm {

  def create(langCode: Article.Lang.Code) =
    contentSetup fill ContentSetup(
      langCode = langCode,
      title = "",
      image = none,
      intro = "",
      body = "",
      translator = none,
    )

  def translate(content: Article.Content) =
    contentSetup fill ContentSetup(
      langCode = "",
      title = content.title,
      image = content.image.some.filter(_.nonEmpty),
      intro = content.intro,
      body = content.body,
      translator = none,
    )

  def edit(langCode: Article.Lang.Code, content: Article.Content) =
    contentSetup fill ContentSetup(
      langCode = langCode,
      title = content.title,
      image = content.image.some,
      intro = content.intro,
      body = content.body,
      translator = content.translator,
    )

  // codes offered by the language select (includes zh-Hans/zh-Hant)
  private val langCodes: Set[Article.Lang.Code] =
    lila.i18n.LangList.allByLangCodesSorted.map(_._1).toSet

  val contentSetup = Form(
    mapping(
      "langCode"   -> stringIn(langCodes),
      "title"      -> cleanText(minLength = 3, maxLength = 50),
      "image"      -> optional(cleanText(minLength = 5, maxLength = 250)),
      "intro"      -> cleanText(minLength = 10, maxLength = 300),
      "body"       -> cleanText(minLength = 50, maxLength = 20000),
      "translator" -> optional(cleanText(minLength = 3, maxLength = 50)),
    )(ContentSetup.apply)(ContentSetup.unapply),
  )

  val state = Form(
    tuple(
      "state" -> stringIn(Article.State.all.map(_.key)),
      "boost" -> optional(number(min = 0, max = 365)),
    ),
  )

  val systemKey = Form(
    single(
      "systemKey" -> cleanText,
    ),
  )

  case class ContentSetup(
      langCode: Article.Lang.Code,
      title: String,
      image: Option[String],
      intro: String,
      body: String,
      translator: Option[String],
  ) {
    def slug = lila.common.String.slugify(title)
  }

}
