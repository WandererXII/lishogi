package lila.tournament

import java.time.DayOfWeek
import java.time.DayOfWeek._
import java.time.Instant
import java.time.Month
import java.time.Month._
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters.lastDayOfMonth
import scala.concurrent.ExecutionContextExecutor

import akka.actor._

import lila.common.LilaTime

final private class TournamentScheduler(
    tournamentRepo: TournamentRepo,
) extends Actor {

  import Schedule.Freq._
  import Schedule.Plan
  import Schedule.Speed._

  import shogi.variant._

  implicit def ec: ExecutionContextExecutor = context.dispatcher

  /* Month plan:
   * First week: Shield standard tournaments
   * Second week: Yearly tournament
   * Third week: Shield variant tournaments
   * Last week: Monthly tournaments
   */

  private[tournament] def allWithConflicts(rightNow: Instant): List[Plan] = {
    val today       = LilaTime.startOfDay(rightNow) atZone LilaTime.zone
    val startOfYear = today withDayOfYear 1

    class OfMonth(fromNow: Int) {
      val firstDay = today.plusMonths(fromNow.toLong) withDayOfMonth 1
      val lastDay  = firstDay `with` lastDayOfMonth

      val firstWeek  = firstDay.plusDays(7L - (firstDay.getDayOfWeek.getValue - 1) % 7)
      val secondWeek = firstWeek plusDays 7
      val thirdWeek  = secondWeek plusDays 7
      val lastWeek   = lastDay.minusDays((lastDay.getDayOfWeek.getValue - 1L) % 7)
    }
    val thisMonth = new OfMonth(0)
    val nextMonth = new OfMonth(1)

    def secondWeekOf(month: Month) = {
      val start = orNextYear(startOfYear `with` month)
      start.plusDays(15L - start.getDayOfWeek.getValue)
    }

    def orNextYear(date: ZonedDateTime) =
      if (date.toInstant isBefore rightNow) date plusYears 1 else date

    val farFuture = today.plusMonths(7).toInstant
    // val threeDays = today.plusDays(3).toInstant

    val birthday = LilaTime.date(2020, 9, 29) atZone LilaTime.zone

    // all dates UTC
    List(
      List( // legendary tournaments!
        {
          val date = orNextYear(birthday withYear today.getYear withHour 12)
          val yo   = date.getYear - 2020
          Schedule(Format.Arena, Unique, Normal, Standard, date.toInstant) plan {
            _.copy(
              name = s"${date.getYear} Lishogi Anniversary",
              icon = "li-anniversary".some,
              minutes = 12 * 60,
              spotlight = Spotlight(
                headline = s"$yo years of free shogi!",
                description = s"""
We've had $yo great shogi years together!

Thank you all, you rock! ありがとうございます！""",
                homepageHours = 32.some,
              ).some,
            )
          }
        },
      ),
      List( // yearly tournaments!
        secondWeekOf(FEBRUARY).onDay(TUESDAY) -> VeryFast,
        secondWeekOf(JULY).onDay(MONDAY)      -> Fast,
        secondWeekOf(NOVEMBER).onDay(FRIDAY)  -> Normal,
      ).map { case (day, speed) =>
        Schedule(Format.Arena, Yearly, speed, Standard, at(day, 13)).plan
      }.filter(_.schedule.at isBefore farFuture),
      List( // yearly variant tournaments!
        secondWeekOf(JANUARY).onDay(WEDNESDAY) -> Minishogi,
        secondWeekOf(APRIL).onDay(WEDNESDAY)   -> Checkshogi,
        secondWeekOf(MAY).onDay(WEDNESDAY)     -> Dobutsu,
        secondWeekOf(JUNE).onDay(WEDNESDAY)    -> Annanshogi,
        secondWeekOf(AUGUST).onDay(WEDNESDAY)  -> Kyotoshogi,
      ).map { case (day, variant) =>
        Schedule(Format.Arena, Yearly, Fast, variant, at(day, 17)).plan
      }.filter(_.schedule.at isBefore farFuture),
      List(thisMonth, nextMonth).flatMap { month =>
        List(
          List( // monthly standard tournaments!
            month.lastWeek.onDay(MONDAY)    -> Normal,
            month.lastWeek.onDay(WEDNESDAY) -> Fast,
            month.lastWeek.onDay(FRIDAY)    -> VeryFast,
          ).map { case (day, speed) =>
            Schedule(Format.Arena, Monthly, speed, Standard, at(day, 13)).plan
          },
          List( // monthly variant tournaments!
            month.firstWeek.onDay(MONDAY)    -> Minishogi,
            month.firstWeek.onDay(TUESDAY)   -> Dobutsu,
            month.firstWeek.onDay(WEDNESDAY) -> Annanshogi,
            month.firstWeek.onDay(THURSDAY)  -> Kyotoshogi,
            month.firstWeek.onDay(FRIDAY)    -> Checkshogi,
          ).map { case (day, variant) =>
            Schedule(Format.Arena, Monthly, Fast, variant, at(day, 17)).plan
          },
          List( // shield tournaments!
            month.firstWeek.onDay(MONDAY)    -> VeryFast,
            month.firstWeek.onDay(WEDNESDAY) -> Fast,
            month.firstWeek.onDay(FRIDAY)    -> Normal,
          ).map { case (day, speed) =>
            Schedule(Format.Arena, Shield, speed, Standard, at(day, 12)) plan {
              _.copy(
                icon = "li-shield".some,
              )
            }
          },
          List( // shield variant tournaments!
            month.thirdWeek.onDay(MONDAY)    -> Minishogi,
            month.thirdWeek.onDay(TUESDAY)   -> Dobutsu,
            month.thirdWeek.onDay(WEDNESDAY) -> Annanshogi,
            month.thirdWeek.onDay(THURSDAY)  -> Kyotoshogi,
            month.thirdWeek.onDay(FRIDAY)    -> Checkshogi,
          ).map { case (day, variant) =>
            Schedule(Format.Arena, Shield, Fast, variant, at(day, 16)) plan {
              _.copy(
                icon = "li-shield".some,
              )
            }
          },
          // List( // weekend round-robin
          //   month.firstWeek.onDay(SATURDAY)  -> Fast,
          //   month.secondWeek.onDay(SATURDAY) -> Slow,
          //   month.thirdWeek.onDay(SATURDAY)  -> Fast,
          //   month.lastWeek.onDay(SATURDAY)   -> Slow,
          // ).map { case (day, speed) =>
          //   Schedule(Format.Robin, Weekend, speed, Standard, at(day, 12)) plan {
          //     _.copy(
          //       icon = "li-weekend".some,
          //     )
          //   }
          // }.filter(_.schedule.at isBefore threeDays),
        ).flatten
      },
    ).flatten filter { _.schedule.at isAfter rightNow }
  }

  private[tournament] def pruneConflicts(scheds: List[Tournament], newTourns: List[Tournament]) =
    newTourns
      .foldLeft(List[Tournament]()) { case (tourns, t) =>
        if (overlaps(t, tourns) || overlaps(t, scheds)) tourns
        else t :: tourns
      }
      .reverse

  private def overlaps(t: Tournament, ts: List[Tournament]): Boolean =
    t.schedule exists { s =>
      ts exists { t2 =>
        t.variant == t2.variant && (t2.schedule ?? {
          case s2 if s.freq.isDailyOrBetter && s2.freq.isDailyOrBetter =>
            s sameDay s2
          case _ => t.overlaps(t2)
        })
      }
    }

  implicit private class DayOfSameWeek(date: ZonedDateTime) {
    // Monday is the first day of the week
    def onDay(day: DayOfWeek): ZonedDateTime = date `with` day
  }

  private def at(day: ZonedDateTime, hour: Int): Instant =
    day.withHour(hour).toInstant

  private case class ScheduleNowWith(dbScheds: List[Tournament])

  def receive = {

    case TournamentScheduler.ScheduleNow =>
      tournamentRepo.scheduledUnfinished dforeach { tourneys =>
        self ! ScheduleNowWith(tourneys)
      }

    case ScheduleNowWith(dbScheds) =>
      val newTourns = allWithConflicts(nowInstant) map { _.build }
      val pruned    = pruneConflicts(dbScheds, newTourns)
      tournamentRepo
        .insert(pruned)
        .logFailure(logger)
        .unit
  }
}

private object TournamentScheduler {

  case object ScheduleNow
}
