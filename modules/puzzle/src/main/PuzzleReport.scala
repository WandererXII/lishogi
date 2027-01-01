package lila.puzzle

import java.time.Instant

import lila.user.User

case class PuzzleReport(
    _id: String,
    puzzle: Puzzle.Id,
    text: Option[String],
    by: User.ID,
    date: Instant,
    closed: Boolean,
) {}

object PuzzleReport {

  def apply(
      puzzle: Puzzle.Id,
      text: Option[String],
      by: User.ID,
  ): PuzzleReport =
    PuzzleReport(
      _id = lila.common.ThreadLocalRandom nextString 8,
      puzzle = puzzle,
      text = text,
      by = by,
      date = nowInstant,
      closed = false,
    )

}
