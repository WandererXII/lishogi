package lila.tournament

import lila.common.LilaTime
import lila.user.User

case class Spotlight(
    headline: String,
    description: String,
    homepageHours: Option[Int] = None, // feature on homepage hours before start
)

object Spotlight {

  import Schedule.Freq._

  def select(tours: List[Tournament], user: Option[User], max: Int): List[Tournament] =
    sort(filter(tours, user), user) take max

  // official tournaments get a head start, but don't hide what's being played right now
  private val officialBonus = 25

  // Variants the user doesn't play come last instead of being hidden,
  // often there is nothing else to show
  private def sort(tours: List[Tournament], user: Option[User]) = {
    val now = nowInstant
    val (played, others) = tours
      .map(t => t -> -(Hotness.score(t, now) + t.isScheduled.??(officialBonus)))
      .sortBy(_._2)
      .map(_._1)
      .partition(t => user.fold(true)(playsVariant(t, _)))
    played ::: others
  }

  private def filter(tours: List[Tournament], user: Option[User]) =
    tours.filter { t =>
      !Hotness.isOver(t) &&
      !Hotness.endsSoon(t) &&
      t.spotlight
        .flatMap(_.homepageHours)
        .map(hours => t.startsAt.minusHours(hours).isBeforeNow)
        .getOrElse(automatically(t, user.isEmpty))
    }

  private def automatically(tour: Tournament, isAnon: Boolean): Boolean =
    tour.schedule.fold(
      (!isAnon || tour.popular) && !Hotness.isPrivate(tour) && {
        (Hotness.isJoinable(tour) && worthJoining(tour)) ||
        (tour.popular && tour.nearImportantMoment) // worth watching
      },
    ) { schedule =>
      tour.startsAt isBefore nowInstant.plusMinutes {
        schedule.freq match {
          case Unique           => 5 * 24 * 60
          case Yearly           => 3 * 24 * 60
          case Monthly | Shield => 36 * 60
          case Weekend          => 12 * 60
          case Weekly           => 6 * 60
          case Daily            => 2 * 60
          case _                => 30
        }
      }
    }

  // User tournaments need to be announced early enough to gather players,
  // long events even more so, but those also shouldn't stay for weeks
  private def worthJoining(tour: Tournament): Boolean = {
    val isSession = Hotness.isSession(tour)
    if (Hotness.hasBegun(tour))
      isSession || {
        val maxDays = if (tour.popular) 7 else 1
        Hotness.minutesRunning(tour) < (tour.minutes / 3 atMost maxDays * 24 * 60)
      }
    else {
      val hoursBefore =
        if (isSession) { if (tour.popular) 24 else 2 }
        else if (tour.popular) 7 * 24
        else 24
      tour.startsAt.minusHours(hoursBefore).isBeforeNow
    }
  }

  private def playsVariant(tour: Tournament, user: User): Boolean =
    tour.variant.standard || user.perfs(tour.perfType).latest ?? { l =>
      LilaTime.plusWeeks(l, 4).isAfterNow
    }

}
