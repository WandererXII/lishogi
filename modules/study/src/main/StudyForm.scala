package lila.study

import play.api.data.Forms._
import play.api.data._

import shogi.format.forsyth.Sfen
import shogi.variant.Variant

import lila.common.Form.cleanNonEmptyText
import lila.common.Form.cleanText
import lila.common.Form.stringIn
import lila.importer.ImportData

object StudyForm {

  object importFree {

    lazy val form = Form(
      mapping(
        "notation" -> nonEmptyText.verifying(ImportData.maxLengthConstraint),
      )(Data.apply)(Data.unapply),
    )

    case class Data(
        notation: String,
    )

  }

  object postGameStudy {

    lazy val form = Form(
      mapping(
        "gameId"      -> nonEmptyText,
        "orientation" -> optional(nonEmptyText),
        "invited"     -> optional(nonEmptyText),
      )(Data.apply)(Data.unapply),
    )

    case class Data(
        gameId: String,
        orientationStr: Option[String],
        invitedUsername: Option[String],
    ) {
      def orientation = orientationStr.flatMap(shogi.Color.fromName) | shogi.Sente
    }

  }

  object importGame {

    lazy val form = Form(
      mapping(
        "gameId"      -> optional(nonEmptyText),
        "orientation" -> optional(nonEmptyText),
        "sfen"        -> optional(lila.common.Form.sfen.clean),
        "notation"    -> optional(nonEmptyText),
        "variant"     -> optional(nonEmptyText),
        "as"          -> optional(nonEmptyText),
      )(Data.apply)(Data.unapply)
        .verifying("Invalid SFEN", _.validSfen),
    )

    case class Data(
        gameId: Option[String] = None,
        orientationStr: Option[String] = None,
        sfen: Option[Sfen] = None,
        notationStr: Option[String] = None,
        variantStr: Option[String] = None,
        asStr: Option[String] = None,
    ) {

      def orientation = orientationStr.flatMap(shogi.Color.fromName) | shogi.Sente

      def variant = (variantStr flatMap shogi.variant.Variant.apply) | shogi.variant.Standard

      def validSfen =
        sfen.fold(true) { sf =>
          sf.toPosition(variant).exists(_.valid(strict = false))
        }

      def as: As =
        asStr match {
          case None | Some("study") => AsNewStudy
          case Some(studyId)        => AsChapterOf(Study.Id(studyId))
        }

      def toChapterData =
        ChapterMaker.Data(
          name = Chapter.Name(""),
          game = gameId,
          variant = variantStr,
          sfen = sfen,
          notation = notationStr,
          orientation = orientation.name,
          mode = ChapterMaker.Mode.Normal.key,
          initial = false,
        )
    }

    sealed trait As
    case object AsNewStudy                    extends As
    case class AsChapterOf(studyId: Study.Id) extends As
  }

  object importNotation {

    lazy val form = Form(
      mapping(
        "name"        -> cleanNonEmptyText,
        "orientation" -> optional(nonEmptyText),
        "variant"     -> optional(nonEmptyText),
        "mode"        -> nonEmptyText.verifying(ChapterMaker.Mode(_).isDefined),
        "initial"     -> boolean,
        "sticky"      -> boolean,
        "notation"    -> nonEmptyText,
        // missing means default, as in ChapterMaker.Data
        "isDefaultName" -> default(boolean, true),
      )(Data.apply)(Data.unapply),
    )

    case class Data(
        name: String,
        orientationStr: Option[String] = None,
        variantStr: Option[String] = None,
        mode: String,
        initial: Boolean,
        sticky: Boolean,
        notation: String,
        isDefaultName: Boolean,
    ) {

      def orientation = orientationStr.flatMap(shogi.Color.fromName) | shogi.Sente

      def toChapterDatas =
        MultiNotation.split(notation, max = 20).value.zipWithIndex map {
          case (oneNotation, index) =>
            ChapterMaker.Data(
              // only the first chapter can be named
              name = Chapter.Name((index == 0) ?? name),
              variant = variantStr,
              notation = oneNotation.some,
              orientation = orientation.name,
              mode = mode,
              initial = initial && index == 0,
              isDefaultName = isDefaultName,
            )
        }
    }
  }

  object api {

    private val userSelection =
      stringIn(Settings.UserSelection.byKey.keySet)
        .transform[Settings.UserSelection](Settings.UserSelection.byKey, _.key)

    val create = Form(
      mapping(
        "name" -> optional(cleanText),
        "visibility" -> optional(
          stringIn(Study.Visibility.byKey.keySet)
            .transform[Study.Visibility](Study.Visibility.byKey, _.key),
        ),
        "computer"  -> default(userSelection, Settings.init.computer),
        "cloneable" -> default(userSelection, Settings.init.cloneable),
        "chat"      -> default(userSelection, Settings.init.chat),
        "sticky"    -> default(boolean, Settings.init.sticky),
      )(CreateData.apply)(CreateData.unapply),
    )

    case class CreateData(
        name: Option[String],
        visibility: Option[Study.Visibility],
        computer: Settings.UserSelection,
        cloneable: Settings.UserSelection,
        chat: Settings.UserSelection,
        sticky: Boolean,
    ) {
      def toImport =
        StudyMaker.ImportGame(
          name = name.map(Study.toName).filter(_.value.nonEmpty),
          settings = Settings(computer, cloneable, chat, sticky).some,
          visibility = visibility,
        )
    }

    val importUsi = Form(
      mapping(
        "usi"         -> nonEmptyText.verifying(ImportData.maxLengthConstraint),
        "name"        -> optional(cleanText),
        "orientation" -> optional(stringIn(shogi.Color.all.map(_.name).toSet)),
        "variant"     -> optional(stringIn(Variant.byKey.keySet)),
        "initial"     -> default(boolean, false),
      )(ImportUsiData.apply)(ImportUsiData.unapply),
    )

    case class ImportUsiData(
        usi: String,
        name: Option[String],
        orientation: Option[String],
        variantKey: Option[String],
        initial: Boolean,
    ) {
      def line = UsiImport(usi, variantKey.fold(Variant.default)(Variant.orDefault))

      def toChapterData =
        ChapterMaker.Data(
          name = Chapter.Name(~name),
          orientation = orientation | shogi.Sente.name,
          initial = initial,
        )
    }
  }

  def topicsForm = Form(single("topics" -> text))

  def topicsForm(topics: StudyTopics) =
    Form(single("topics" -> text)) fill topics.value.map(_.value).mkString(", ")
}
