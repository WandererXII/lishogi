package lila.tournament

import scala.concurrent.duration._

import reactivemongo.api.ReadPreference

import shogi.variant.Variant

import lila.common.Icons
import lila.common.LilaTime
import lila.db.dsl._
import lila.memo.CacheApi._
import lila.user.User

final class RevolutionApi(
    tournamentRepo: TournamentRepo,
    cacheApi: lila.memo.CacheApi,
)(implicit ec: scala.concurrent.ExecutionContext) {

  import BSONHandlers._
  import Revolution._

  def active(u: User): Fu[List[Award]] = cache.getUnit dmap { ~_.get(u.id) }

  private[tournament] def clear() = cache.invalidateUnit()

  private val cache = cacheApi.unit[PerOwner] {
    _.refreshAfterWrite(1 day)
      .buildAsyncFuture { _ =>
        tournamentRepo.coll
          .find(
            $doc(
              "schedule.freq" -> scheduleFreqHandler.writeTry(Schedule.Freq.Unique).get,
              "startsAt" $lt nowInstant $gt LilaTime.minusYears(nowInstant, 1).minusDays(1),
              "name" $regex Revolution.namePattern,
              "status" -> statusBSONHandler.writeTry(Status.Finished).get,
            ),
            $doc("winner" -> true, "variant" -> true).some,
          )
          .cursor[Bdoc](ReadPreference.secondaryPreferred)
          .list() map { docOpt =>
          val awards =
            for {
              doc     <- docOpt
              winner  <- doc.getAsOpt[User.ID]("winner")
              variant <- doc.int("variant") flatMap Variant.apply
              id      <- doc.getAsOpt[Tournament.ID]("_id")
            } yield Award(
              owner = winner,
              variant = variant,
              tourId = id,
            )
          awards.groupBy(_.owner)
        }
      }
  }
}

object Revolution {

  val namePattern = """ Revolution #\d+$"""
  val nameRegex   = namePattern.r

  def is(tour: Tournament) = tour.isUnique && nameRegex.pattern.matcher(tour.name).find

  case class Award(
      owner: User.ID,
      variant: Variant,
      tourId: Tournament.ID,
  ) {
    val icon = lila.rating.PerfType.byVariant(variant).fold(Icons.standard)(_.icon)
  }

  type PerOwner = Map[User.ID, List[Award]]
}
