package lila.learn

case class StageProgress(scores: Vector[StageProgress.Score]) extends AnyVal {

  import StageProgress._

  // keeps the best score of each level, a lower replay never undoes a higher one
  def withScore(level: Int, s: Score) =
    if (level < 1 || level > maxLevel || scores.lift(level - 1).exists(_.value >= s.value)) this
    else
      copy(
        scores = (0 until scores.size.max(level))
          .map { i =>
            scores.lift(i) | Score(0)
          }
          .updated(level - 1, s)
          .toVector,
      )
}

object StageProgress {

  def empty = StageProgress(scores = Vector.empty)

  val maxLevel = 32
  val maxScore = 3

  case class Score(value: Int) extends AnyVal
}
