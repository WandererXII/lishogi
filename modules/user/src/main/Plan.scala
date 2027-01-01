package lila.user

import java.time.Instant

import lila.common.LilaTime

case class Plan(
    active: Boolean,
    since: Option[Instant],
) {

  def disable = copy(active = false)

  def enable =
    copy(
      active = true,
      since = since orElse nowInstant.some,
    )

  def isEmpty = !active && since.isEmpty

  def nonEmpty = !isEmpty option this

  def sinceDate = since | nowInstant

  def months: Int =
    since.fold(0) { s =>
      (LilaTime.monthsBetween(s, nowInstant) + 1) atLeast 1
    }
}

object Plan {

  val empty = Plan(active = false, none)
  def start = Plan(active = true, nowInstant.some)

  private[user] val planBSONHandler = reactivemongo.api.bson.Macros.handler[Plan]
}
