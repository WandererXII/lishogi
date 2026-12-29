package lila.puzzle

import play.api.data.Forms._
import play.api.data._

import lila.common.Form.cleanText
import lila.common.Form.numberIn
import lila.common.Form.stringIn

object PuzzleForm {

  case class RoundData(win: Boolean, rating: Option[Boolean], replayDays: Option[Int]) {
    def result = Result(win)

    def noRating = rating.has(false)
  }

  val round = Form(
    mapping(
      "win"        -> boolean,
      "rating"     -> optional(boolean),
      "replayDays" -> optional(numberIn(PuzzleDashboard.dayChoices)),
    )(RoundData.apply)(RoundData.unapply),
  )

  val vote = Form(
    single("vote" -> boolean),
  )

  val themeVote = Form(
    single("vote" -> optional(boolean)),
  )

  val difficulty = Form(
    single("difficulty" -> stringIn(PuzzleDifficulty.all.map(_.key).toSet)),
  )

  val newPuzzles = Form(
    mapping(
      "sfens"  -> nonEmptyText,
      "source" -> optional(text),
    )(Tuple2.apply)(Tuple2.unapply),
  )

  val report = Form(
    mapping(
      "puzzleId" -> nonEmptyText,
      "text"     -> optional(cleanText(maxLength = 300)),
    )(Tuple2.apply)(Tuple2.unapply),
  )

  object mobile {

    case class Batch(
        nb: Option[Int],
        difficulty: Option[PuzzleDifficulty],
        exclude: Set[Puzzle.Id],
    )

    val maxExclude = 300

    val batch = Form(
      mapping(
        "nb" -> optional(number),
        "difficulty" -> optional(stringIn(PuzzleDifficulty.all.map(_.key).toSet))
          .transform[Option[PuzzleDifficulty]](_.flatMap(PuzzleDifficulty.find), _.map(_.key)),
        "exclude" -> list(text.verifying("Invalid puzzle id", _ matches """\w{5}"""))
          .verifying(s"At most $maxExclude puzzles", _.sizeIs <= maxExclude)
          .transform[Set[Puzzle.Id]](_.map(Puzzle.Id(_)).toSet, _.toList.map(_.value)),
      )(Batch.apply)(Batch.unapply),
    )

    case class Solution(id: String, theme: String, win: Boolean, rated: Boolean)

    val solutions = Form(
      single(
        "solutions" -> list(
          mapping(
            "id"    -> nonEmptyText,
            "theme" -> nonEmptyText,
            "win"   -> boolean,
            "rated" -> default(boolean, true),
          )(Solution.apply)(Solution.unapply),
        ),
      ),
    )

  }
}
