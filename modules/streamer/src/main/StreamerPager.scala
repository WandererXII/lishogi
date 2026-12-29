package lila.streamer

import reactivemongo.api._

import lila.common.paginator.Paginator
import lila.db.dsl._
import lila.db.paginator.Adapter
import lila.user.User
import lila.user.UserRepo

final class StreamerPager(
    coll: Coll,
    userRepo: UserRepo,
    maxPerPage: lila.common.config.MaxPerPage,
)(implicit ec: scala.concurrent.ExecutionContext) {

  import BsonHandlers._
  private val F = Streamer.BSONFields

  def notLive(
      page: Int,
      live: LiveStreams,
      approvalRequested: Boolean = false,
  ): Fu[Paginator[Streamer.WithUser]] = {
    val adapter = new Adapter[Streamer](
      collection = coll,
      selector =
        if (approvalRequested) approvalRequestedSelector
        else
          $doc(
            F.approvalGranted -> true,
            F.listed          -> Streamer.Listed(true),
            F.id $nin live.streams.map(_.streamer.id),
          ),
      projection = none,
      sort = if (approvalRequested) $sort asc F.updatedAt else $sort desc F.liveAt,
    ) mapFutureList withUsers
    Paginator(
      adapter = adapter,
      currentPage = page,
      maxPerPage = maxPerPage,
    )
  }

  def nextRequestId: Fu[Option[Streamer.Id]] =
    coll.primitiveOne[Streamer.Id](
      $doc(approvalRequestedSelector),
      $sort asc F.updatedAt,
      F.id,
    )

  private val approvalRequestedSelector =
    $doc(
      F.approvalRequested -> true,
      F.approvalIgnored   -> false,
    )

  private def withUsers(streamers: Seq[Streamer]): Fu[Seq[Streamer.WithUser]] =
    userRepo.withColl {
      _.optionsByOrderedIds[User, User.ID](
        streamers.map(_.id.value),
        none,
        ReadPreference.secondaryPreferred,
      )(_.id)
    } map { users =>
      streamers zip users collect { case (streamer, Some(user)) =>
        Streamer.WithUser(streamer, user)
      }
    }
}
