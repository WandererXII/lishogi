package lila.coach

import scala.concurrent.duration._

import org.joda.time.DateTime

import lila.db.dsl._
import lila.security.Granter
import lila.user.User
import lila.user.UserRepo

final class CoachApi(
    coachColl: Coll,
    userRepo: UserRepo,
    cacheApi: lila.memo.CacheApi,
)(implicit ec: scala.concurrent.ExecutionContext) {

  import BsonHandlers._
  import Coach.{ BSONFields => F }

  def byId(id: Coach.Id): Fu[Option[Coach]] = coachColl.byId[Coach](id.value)

  def find(username: String): Fu[Option[Coach.WithUser]] =
    userRepo named username flatMap { _ ?? find }

  def find(user: User): Fu[Option[Coach.WithUser]] =
    Granter(_.Coach)(user) ?? {
      byId(Coach.Id(user.id)) dmap {
        _ map withUser(user)
      }
    }

  def findOrInit(user: User): Fu[Option[Coach.WithUser]] =
    Granter(_.Coach)(user) ?? {
      find(user) orElse {
        val c = Coach.WithUser(Coach make user, user)
        coachColl.insert
          .one(c.coach)
          .inject(c.some)
          .recoverWith(lila.db.recoverDuplicateKey(_ => find(user))) // lost a race
      }
    }

  def isListedCoach(user: User): Fu[Boolean] =
    Granter(_.Coach)(user) ?? coachColl.exists(
      $id(user.id) ++ $doc(F.listed -> true, F.approved -> true),
    )

  def setSeenAt(user: User): Funit =
    Granter(_.Coach)(user) ?? coachColl.update
      .one($id(user.id), $set(F.userSeenAt -> DateTime.now))
      .void

  def setRating(userPre: User): Funit =
    Granter(_.Coach)(userPre) ?? {
      userRepo.byId(userPre.id) flatMap {
        _ ?? { user =>
          coachColl.update
            .one($id(user.id), $set(F.userRating -> user.perfs.bestStandardRating))
            .void
        }
      }
    }

  def updateProfile(coach: Coach, data: CoachProfileForm.Data): Funit =
    coachColl.update
      .one(
        $id(coach.id),
        $set(
          F.listed      -> data.listed,
          F.available   -> data.available,
          F.languages   -> data.languages,
          F.profile     -> data.profile,
          F.picturePath -> data.picturePath,
          F.updatedAt   -> DateTime.now,
        ) ++ data.picturePath.isEmpty.??($unset(F.picturePath)),
      )
      .void

  private[coach] def toggleApproved(username: String, value: Boolean): Fu[String] =
    coachColl.update.one(
      $id(User.normalize(username)),
      $set(F.approved -> value),
    ) dmap { result =>
      if (result.n > 0) "Done!"
      else "No such coach"
    }

  def remove(userId: User.ID): Funit = coachColl.updateField($id(userId), F.listed, false).void

  private val languagesCache = cacheApi.unit[Set[String]] {
    _.refreshAfterWrite(1 hour)
      .buildAsyncFuture { _ =>
        coachColl.secondaryPreferred.distinctEasy[String, Set](
          F.languages,
          $doc(F.listed -> true, F.approved -> true),
        )
      }
  }
  def allLanguages: Fu[Set[String]] = languagesCache.get {}

  private def withUser(user: User)(coach: Coach) = Coach.WithUser(coach, user)

}
