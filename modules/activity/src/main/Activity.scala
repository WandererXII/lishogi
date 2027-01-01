package lila.activity

import lila.activity.activities._
import lila.common.Day
import lila.common.TimeInterval
import lila.user.User

case class Activity(
    id: Activity.ID,
    userId: User.ID,
    day: Day,
    games: Option[Games] = None,
    posts: Option[Posts] = None,
    puzzles: Option[Puzzles] = None,
    simuls: Option[Simuls] = None,
    corres: Option[Corres] = None,
    patron: Option[Patron] = None,
    follows: Option[Follows] = None,
    studies: Option[Studies] = None,
    teams: Option[Teams] = None,
    stream: Boolean = false,
) {

  def date = day.toDate

  def interval = TimeInterval day date

  def isEmpty =
    !stream && List(
      games,
      posts,
      puzzles,
      simuls,
      corres,
      patron,
      follows,
      studies,
      teams,
    )
      .forall(_.isEmpty)
}

object Activity {

  type ID = String

  val expireAfterDays = 31

  def make(userId: User.ID) =
    Activity(
      id = lila.common.ThreadLocalRandom nextString 8,
      userId = userId,
      day = Day.today,
    )
}
