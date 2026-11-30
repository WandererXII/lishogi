package lila.learn

import play.api.data.Forms._
import play.api.data._

object LearnForm {

  private val scoreEntryMapping = mapping(
    "stage" -> nonEmptyText(maxLength = 30).verifying("Invalid stage", _ matches "[a-zA-Z0-9]+"),
    "level" -> number(min = 1, max = StageProgress.maxLevel),
    "score" -> number(min = 0, max = StageProgress.maxScore),
  )(ScoreEntry.apply)(ScoreEntry.unapply)

  val scoreForm = Form(scoreEntryMapping)

  val scoresForm = Form(
    mapping(
      "scores" -> list(scoreEntryMapping).verifying("Too many scores", _.sizeIs <= 200),
    )(identity)(Some(_)),
  )

}
