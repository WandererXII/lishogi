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
  import CoachPager._

  def apply(lang: Option[Lang], order: Order, page: Int): Fu[Paginator[Coach.WithUser]] = {
    val adapter = new Adapter[Coach](
      collection = coll,
      selector = $doc(
        F.listed   -> true,
        F.approved -> true,
      ) ++ lang.?? { l =>
        $doc(F.languages -> l.code)
      },
      projection = none,
      sort = order.predicate,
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

object CoachPager {

  sealed abstract class Order(
      val key: String,
      val name: lila.i18n.I18nKey,
      val predicate: Bdoc,
  )

  object Order {
    case object Login
        extends Order(
          "login",
          lila.i18n.I18nKeys.coach.lastLogin,
          $sort desc Coach.BSONFields.userSeenAt,
        )
    case object LishogiRating
        extends Order(
          "rating",
          lila.i18n.I18nKeys.coach.lishogiRating,
          $sort desc Coach.BSONFields.userRating,
        )
    case object Alphabetical
        extends Order(
          "alphabetical",
          lila.i18n.I18nKeys.coach.alphabetical,
          $sort asc Coach.BSONFields.id,
        )

    val default                   = Login
    val all                       = List(Login, LishogiRating, Alphabetical)
    def apply(key: String): Order = all.find(_.key == key) | default
  }
}
