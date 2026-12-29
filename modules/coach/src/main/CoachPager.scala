package lila.coach

import play.api.i18n.Lang

import reactivemongo.api._

import lila.common.paginator.Paginator
import lila.db.dsl._
import lila.db.paginator.Adapter
import lila.user.User
import lila.user.UserRepo

final class CoachPager(
    userRepo: UserRepo,
    coll: Coll,
)(implicit ec: scala.concurrent.ExecutionContext) {

  val maxPerPage = lila.common.config.MaxPerPage(10)

  import BsonHandlers._
  import Coach.{ BSONFields => F }

  def apply(lang: Option[Lang], page: Int): Fu[Paginator[Coach.WithUser]] = {
    val adapter = new Adapter[Coach](
      collection = coll,
      selector = $doc(
        F.listed   -> true,
        F.approved -> true,
      ) ++ lang.?? { l =>
        $doc(F.languages -> l.code)
      },
      projection = none,
      sort = $sort desc F.userSeenAt,
    ) mapFutureList withUsers
    Paginator(
      adapter = adapter,
      currentPage = page,
      maxPerPage = maxPerPage,
    )
  }

  private def withUsers(coaches: Seq[Coach]): Fu[Seq[Coach.WithUser]] =
    userRepo.withColl {
      _.optionsByOrderedIds[User, User.ID](
        coaches.map(_.id.value),
        none,
        ReadPreference.secondaryPreferred,
      )(
        _.id,
      )
    } map { users =>
      coaches zip users collect { case (coach, Some(user)) =>
        Coach.WithUser(coach, user)
      }
    }
}
