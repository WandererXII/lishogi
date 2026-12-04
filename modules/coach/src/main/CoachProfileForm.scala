package lila.coach

import play.api.data.Forms._
import play.api.data._
import play.api.data.format.Formatter
import play.api.i18n.Lang
import play.api.libs.json._

import lila.i18n.LangList

object CoachProfileForm {

  def edit(coach: Coach) =
    Form(
      mapping(
        "listed"    -> boolean,
        "available" -> boolean,
        "languages" -> of(languagesFormatter),
        "profile" -> mapping(
          "headline"           -> optional(text(minLength = 5, maxLength = 170)),
          "hourlyRate"         -> optional(text(minLength = 3, maxLength = 140)),
          "description"        -> optional(richText),
          "playingExperience"  -> optional(richText),
          "teachingExperience" -> optional(richText),
          "otherExperience"    -> optional(richText),
          "skills"             -> optional(richText),
          "methodology"        -> optional(richText),
          "youtubeVideos"      -> optional(nonEmptyText(maxLength = 2000)),
          "youtubeChannel" -> optional(
            nonEmptyText(maxLength = 300).verifying(
              lila.i18n.I18nKeys.coach.youtubeChannelUrlInvalid.key,
              UrlList.youtubeChannel(_).isDefined,
            ),
          ),
          "publicStudies" -> optional(nonEmptyText(maxLength = 2000)),
        )(CoachProfile.apply)(CoachProfile.unapply),
        "picturePath" -> optional(nonEmptyText(maxLength = 300)),
      )(Data.apply)(Data.unapply),
    ) fill Data(
      listed = coach.listed.value,
      available = coach.available.value,
      languages = coach.languages,
      profile = coach.profile,
      picturePath = coach.picturePath.map(_.value),
    )

  case class Data(
      listed: Boolean,
      available: Boolean,
      languages: List[String],
      profile: CoachProfile,
      picturePath: Option[String],
  )

  // the Tagify input value: [{"value":"English","code":"en-US"}, ...]
  // binds to up to 10 known language codes; unbinds to the same JSON, which Tagify loads as is
  private val languagesFormatter: Formatter[List[String]] = new Formatter[List[String]] {
    private val codesReads = Reads.list((__ \ "code").read[String])

    def bind(key: String, data: Map[String, String]) =
      data
        .get(key)
        .flatMap(json => scala.util.Try(Json.parse(json)).toOption)
        .flatMap(_.asOpt(codesReads))
        .map(_.take(10).flatMap(Lang.get).filter(LangList.allLangs.contains).map(_.code).distinct)
        .filter(_.nonEmpty)
        .toRight(Seq(FormError(key, "error.required")))

    def unbind(key: String, codes: List[String]) =
      Map(key -> Json.stringify(Json.toJson(codes.flatMap(Lang.get).map { lang =>
        Json.obj("value" -> LangList.name(lang), "code" -> lang.code)
      })))
  }

  import CoachProfile.RichText

  implicit private val richTextFormat: Formatter[RichText] =
    lila.common.Form.formatter.stringFormatter[RichText](_.value, RichText.apply)
  private def richText =
    of[RichText].verifying(lila.common.Form.constraint.maxLength[RichText](_.value)(20000))
}
