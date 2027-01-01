package lila.tournament

import java.time.Instant
import scala.concurrent.Await
import scala.concurrent.Promise
import scala.concurrent.duration._

import akka.actor._
import org.specs2.mutable.Specification

class TournamentScheduleTest extends Specification {

  import Schedule.Freq._

  private def withScheduler[A](f: TournamentScheduler => A): A = {
    val system  = ActorSystem("schedule-test")
    val promise = Promise[TournamentScheduler]()
    try {
      system.actorOf(Props {
        val scheduler = new TournamentScheduler(null)
        promise.success(scheduler)
        scheduler
      })
      f(Await.result(promise.future, 10.seconds))
    } finally {
      Await.result(system.terminate(), 10.seconds)
      ()
    }
  }

  private def scheduled(now: String, freqs: Schedule.Freq*): List[String] =
    withScheduler {
      _.allWithConflicts(Instant.parse(now))
        .map(_.schedule)
        .filter(s => freqs contains s.freq)
        .sortBy(_.at)
        .map(s => s"${s.at} ${s.speed.key} ${s.variant.key}")
    }

  "schedule" should {
    "have monthly tournaments this month and the next" in {
      scheduled("2027-11-01T00:00:01Z", Monthly) must_== List(
        "2027-11-08T17:00:00Z fast minishogi",
        "2027-11-09T17:00:00Z fast dobutsu",
        "2027-11-10T17:00:00Z fast annanshogi",
        "2027-11-11T17:00:00Z fast kyotoshogi",
        "2027-11-12T17:00:00Z fast checkshogi",
        "2027-11-29T13:00:00Z normal standard",
        "2027-12-01T13:00:00Z fast standard",
        "2027-12-03T13:00:00Z veryFast standard",
        "2027-12-06T17:00:00Z fast minishogi",
        "2027-12-07T17:00:00Z fast dobutsu",
        "2027-12-08T17:00:00Z fast annanshogi",
        "2027-12-09T17:00:00Z fast kyotoshogi",
        "2027-12-10T17:00:00Z fast checkshogi",
        "2027-12-27T13:00:00Z normal standard",
        "2027-12-29T13:00:00Z fast standard",
        "2027-12-31T13:00:00Z veryFast standard",
      )
    }
    "have yearly tournaments up to 7 months ahead" in {
      scheduled("2027-06-03T17:00:01Z", Yearly, Unique) must_== List(
        "2027-07-12T13:00:00Z fast standard",
        "2027-08-11T17:00:00Z fast kyotoshogi",
        "2027-09-29T12:00:00Z normal standard",
        "2027-11-19T13:00:00Z normal standard",
      )
    }
    "move passed yearly tournaments to the next year" in {
      scheduled("2027-11-30T13:00:01Z", Yearly, Unique) must_== List(
        "2028-01-12T17:00:00Z fast minishogi",
        "2028-02-15T13:00:00Z veryFast standard",
        "2028-04-12T17:00:00Z fast checkshogi",
        "2028-05-17T17:00:00Z fast dobutsu",
        "2028-06-14T17:00:00Z fast annanshogi",
        "2028-09-29T12:00:00Z normal standard",
      )
    }
  }
}
