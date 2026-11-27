package lila.user

import org.joda.time.DateTime
import org.joda.time.Months

case class Plan(
    active: Boolean,
    since: Option[DateTime],
) {

  def disable = copy(active = false)

  def enable =
    copy(
      active = true,
      since = since orElse DateTime.now.some,
    )

  def isEmpty = !active && since.isEmpty

  def nonEmpty = !isEmpty option this

  def sinceDate = since | DateTime.now

  def months: Int =
    since.fold(0) { s =>
      (Months.monthsBetween(s, DateTime.now).getMonths + 1) atLeast 1
    }
}

object Plan {

  val empty = Plan(active = false, none)
  def start = Plan(active = true, DateTime.now.some)

  import lila.db.dsl._
  private[user] val planBSONHandler = reactivemongo.api.bson.Macros.handler[Plan]
}
