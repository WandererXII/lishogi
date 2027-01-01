package lila.tournament

import org.joda.time.DateTime
import reactivemongo.akkastream.cursorProducer
import reactivemongo.api.ReadPreference
import reactivemongo.api.bson._

import lila.db.dsl._
import lila.game.Game
import lila.tournament.BSONHandlers._
import lila.user.User

final class ArrangementRepo(val coll: Coll)(implicit
    ec: scala.concurrent.ExecutionContext,
) {

  private def selectTour(tourId: Tournament.ID) = $doc(Arrangement.BSONFields.tourId -> tourId)
  private def selectUser(userId: User.ID)       = $doc(Arrangement.BSONFields.users -> userId)

  private def selectTourUser(tourId: Tournament.ID, userId: User.ID) =
    $doc(
      Arrangement.BSONFields.tourId -> tourId,
      Arrangement.BSONFields.users  -> userId,
    )
  // to hit tour index
  private def selectTourGame(tourId: Tournament.ID, gameId: Game.ID) =
    $doc(
      Arrangement.BSONFields.tourId -> tourId,
      Arrangement.BSONFields.gameId -> gameId,
    )

  private val selectPlaying     = $doc(Arrangement.BSONFields.status $lt shogi.Status.Mate.id)
  private val selectWithGame    = $doc(Arrangement.BSONFields.gameId $exists true)
  private val selectWithoutGame = $doc(Arrangement.BSONFields.gameId $exists false)
  private val selectUnfinished = $or(
    Arrangement.BSONFields.status $lt shogi.Status.Mate.id,
    Arrangement.BSONFields.status $exists false,
  )

  def byId(id: Arrangement.ID): Fu[Option[Arrangement]] = coll.byId[Arrangement](id)

  def byIdAndTour(id: Arrangement.ID, tourId: Tournament.ID): Fu[Option[Arrangement]] =
    coll.one[Arrangement]($id(id) ++ selectTour(tourId))

  def byGame(tourId: Tournament.ID, gameId: Game.ID): Fu[Option[Arrangement]] =
    coll.one[Arrangement](selectTourGame(tourId, gameId))

  def nameById(id: Arrangement.ID): Fu[Option[String]] =
    coll.primitiveOne[String]($id(id), Arrangement.BSONFields.name)

  // oldest first, the ones without a creation date keep their stored order
  def allByTour(tourId: Tournament.ID): Fu[List[Arrangement]] =
    coll
      .list[Arrangement](selectTour(tourId))
      .dmap(_.sortBy(_.createdAt.fold(0L)(_.getMillis)))

  def clearUnfinished(tourId: Tournament.ID) =
    coll.update
      .one(
        selectTour(tourId) ++ selectUnfinished,
        $unset(
          Arrangement.BSONFields.gameId,
          Arrangement.BSONFields.status,
          Arrangement.BSONFields.startedAt,
          Arrangement.BSONFields.scheduledAt,
          Arrangement.BSONFields.u1ScheduledAt,
          Arrangement.BSONFields.u2ScheduledAt,
          Arrangement.BSONFields.lockedScheduledAt,
          Arrangement.BSONFields.lastNotified,
          Arrangement.BSONFields.updatedAt,
        ),
        multi = true,
      )
      .void

  def removeUnfinished(tourId: Tournament.ID) =
    coll.delete.one(selectTour(tourId) ++ selectUnfinished).void

  def find(tourId: Tournament.ID, userId: User.ID): Fu[List[Arrangement]] =
    coll.list[Arrangement](selectTourUser(tourId, userId))

  def findPlaying(tourId: Tournament.ID, userId: User.ID): Fu[List[Arrangement]] =
    coll.list[Arrangement](selectTourUser(tourId, userId) ++ selectPlaying)

  def isPlaying(tourId: Tournament.ID, userId: User.ID): Fu[Boolean] =
    coll.exists(selectTourUser(tourId, userId) ++ selectPlaying)

  def countByTour(tourId: Tournament.ID): Fu[Int] =
    coll.countSel(selectTour(tourId))

  def countWithGame(tourId: Tournament.ID): Fu[Int] =
    coll.countSel(selectTour(tourId) ++ selectWithGame)

  def update(arrangement: Arrangement): Funit =
    coll.update.one($id(arrangement.id), arrangement, upsert = true).void

  def finish(g: lila.game.Game, arr: Arrangement) =
    if (g.aborted)
      coll.update
        .one(
          $id(arr.id),
          $unset(
            Arrangement.BSONFields.gameId,
            Arrangement.BSONFields.status,
            Arrangement.BSONFields.startedAt,
          ),
        )
        .void
    else
      coll.update
        .one(
          $id(arr.id),
          $set(
            Arrangement.BSONFields.status -> g.status.id,
            Arrangement.BSONFields.winner -> g.winnerUserId.map(arr.user1.map(_.id).contains),
            Arrangement.BSONFields.plies  -> g.plies,
          ) ++ $unset(
            Arrangement.BSONFields.lastNotified,
            Arrangement.BSONFields.lockedScheduledAt,
            Arrangement.BSONFields.updatedAt,
          ),
        )
        .void

  def setLastNotified(id: Arrangement.ID, date: DateTime) =
    coll.updateField($id(id), Arrangement.BSONFields.lastNotified, date).void

  def delete(id: Arrangement.ID) = coll.delete.one($id(id)).void

  def removeByTour(tourId: Tournament.ID) = coll.delete.one(selectTour(tourId)).void

  // current games only, annulled ones (prevGameIds) are not part of the tournament
  def gameIdsByTour(tourId: Tournament.ID): Fu[List[Game.ID]] =
    coll.distinctEasy[Game.ID, List](
      Arrangement.BSONFields.gameId,
      selectTour(tourId) ++ selectWithGame,
      ReadPreference.secondaryPreferred,
    )

  def recentGameIdsByTourAndUserId(
      tourId: Tournament.ID,
      userId: User.ID,
      nb: Int,
  ): Fu[List[Tournament.ID]] =
    coll
      .find(
        selectTourUser(tourId, userId) ++ selectWithGame,
        $doc(Arrangement.BSONFields.gameId -> true).some,
      )
      .sort($doc(Arrangement.BSONFields.startedAt -> -1))
      .cursor[Bdoc]()
      .list(nb)
      .dmap {
        _.flatMap(_.getAsOpt[Game.ID](Arrangement.BSONFields.gameId))
      }

  private[tournament] def countByTourIdAndUserIds(tourId: Tournament.ID): Fu[Map[User.ID, Int]] = {
    val max = 10_000
    coll
      .aggregateList(maxDocs = max) { framework =>
        import framework._
        Match(selectTour(tourId) ++ selectWithGame) -> List(
          Project($doc(Arrangement.BSONFields.users -> true, Arrangement.BSONFields.id -> false)),
          UnwindField(Arrangement.BSONFields.users),
          GroupField(Arrangement.BSONFields.users)("nb" -> SumAll),
          Sort(Descending("nb")),
          Limit(max),
        )
      }
      .map {
        _.view
          .flatMap { doc =>
            doc.getAsOpt[User.ID]("_id") flatMap { uid =>
              doc.int("nb") map { uid -> _ }
            }
          }
          .toMap
      }
  }

  private[tournament] def rawStats(tourId: Tournament.ID): Fu[List[Bdoc]] = {
    coll.aggregateList(maxDocs = 3) { framework =>
      import framework._
      Match(selectTour(tourId) ++ selectWithGame) -> List(
        Project(
          $doc(
            Arrangement.BSONFields.id -> false,
            // w = user1 won, c = user1 is sente -> "sente won" when they match; draws stay null
            "sw" -> $doc(
              "$cond" -> $arr(
                $doc("$eq" -> $arr($doc("$type" -> s"$$${Arrangement.BSONFields.winner}"), "bool")),
                $doc(
                  "$eq" -> $arr(
                    s"$$${Arrangement.BSONFields.winner}",
                    s"$$${Arrangement.BSONFields.color}",
                  ),
                ),
                BSONNull,
              ),
            ),
            Arrangement.BSONFields.plies -> true,
          ),
        ),
        GroupField("sw")(
          "games" -> SumAll,
          "moves" -> SumField(Arrangement.BSONFields.plies),
        ),
      )
    }
  }

  private[tournament] def upcomingAdapter(user: User) =
    new lila.db.paginator.Adapter[Arrangement](
      collection = coll,
      selector = selectUser(user.id) ++ selectWithoutGame ++
        $doc(Arrangement.BSONFields.scheduledAt $gt DateTime.now.minusHours(48)),
      projection = none,
      sort = $sort asc Arrangement.BSONFields.scheduledAt,
      readPreference = ReadPreference.secondaryPreferred,
    )

  private[tournament] def updatedAdapter(user: User) =
    new lila.db.paginator.Adapter[Arrangement](
      collection = coll,
      selector = selectUser(user.id) ++ $doc(Arrangement.BSONFields.updatedAt $exists true),
      projection = none,
      sort = $sort desc Arrangement.BSONFields.updatedAt,
      readPreference = ReadPreference.secondaryPreferred,
    )

}
