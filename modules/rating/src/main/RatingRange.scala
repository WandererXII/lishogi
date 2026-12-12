package lila.rating

import lila.common.Maths.closestMultipleOf

case class RatingRange(min: Int, max: Int) {

  def contains(rating: Int) =
    (min <= RatingRange.min || rating >= min) &&
      (max >= RatingRange.max || rating <= max)

  def withinLimits(rating: Int, delta: Int, multipleOf: Int) =
    copy(
      min = closestMultipleOf(multipleOf, min.atMost(rating + delta)),
      max = closestMultipleOf(multipleOf, max.atLeast(rating - delta)),
    )

  override def toString = s"$min-$max"
}

object RatingRange {

  val min = Glicko.minRating
  val max = Glicko.maxRating

  val broad   = RatingRange(min, max)
  val default = broad

  // ^\d{3,4}\-\d{3,4}$
  def apply(from: String): Option[RatingRange] =
    parse(from) flatMap { case (min, max) => bounded(min, max) }

  // "below-above": a range around the rating
  def apply(rating: Int, deltas: String): Option[RatingRange] =
    parse(deltas) flatMap { case (below, above) => bounded(rating - below, rating + above) }

  private def parse(str: String): Option[(Int, Int)] =
    for {
      a <- str.takeWhile('-' !=).toIntOption
      b <- str.dropWhile('-' !=).drop(1).toIntOption
    } yield (a, b)

  private def bounded(rawMin: Int, rawMax: Int): Option[RatingRange] = {
    val min = rawMin atLeast RatingRange.min
    val max = rawMax atMost RatingRange.max
    (min < max) option RatingRange(min, max)
  }

  def orDefault(from: String)         = apply(from) | default
  def orDefault(from: Option[String]) = from.flatMap(apply) | default

  def noneIfDefault(from: String) =
    if (from == default.toString) none
    else apply(from).filter(_ != default)

  def valid(from: String) = apply(from).isDefined
}
