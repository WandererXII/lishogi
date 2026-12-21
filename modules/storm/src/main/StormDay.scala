package lila.storm

import scala.concurrent.ExecutionContext

import reactivemongo.api.ReadPreference

import lila.common.Bus
import lila.common.Day
import lila.common.config.MaxPerPage
import lila.common.paginator.Paginator
import lila.db.dsl._
import lila.db.paginator.Adapter
import lila.user.User
import lila.user.UserRepo

// stores data of the best run of the day
// plus the number of runs
case class StormDay(
    _id: String,
    userId: User.ID,
    day: Day,
    score: Int,
    moves: Int,
    errors: Int,
    combo: Int,
    time: Int,
    highest: Int,
    runs: Int,
) {

  def accuracyPercent: Float = 100 * (moves - errors) / moves.toFloat
}

object StormDay {

  // one document per user and day; `_id` is random, like activity documents
  object BSONFields {
    val id      = "_id"
    val userId  = "u"
    val day     = "d"
    val score   = "score"
    val moves   = "moves"
    val errors  = "errors"
    val combo   = "combo"
    val time    = "time"
    val highest = "highest"
    val runs    = "runs"
  }

  private[storm] def byUser(userId: User.ID): Bdoc = $doc(BSONFields.userId -> userId)

  private[storm] def byUserAndDay(userId: User.ID, day: Day): Bdoc =
    byUser(userId) ++ $doc(BSONFields.day -> day.value)
}

final class StormDayApi(coll: Coll, highApi: StormHighApi, userRepo: UserRepo, sign: StormSign)(
    implicit ctx: ExecutionContext,
) {

  import StormBsonHandlers._
  import StormDay._

  // none when the run was not saved
  def addRun(
      data: StormForm.RunData,
      user: Option[User],
  ): Fu[Option[Option[StormHigh.NewHigh]]] = {
    lila.mon.storm.run.score(user.isDefined).record(data.score)
    user ?? { u =>
      if (sign.check(u, ~data.signed)) {
        Bus.publish(lila.hub.actorApi.storm.StormRun(u.id, data.score), "stormRun")
        // one day for the whole run, so a run around midnight is stored and cached consistently
        val today = Day.today
        highApi.get(u.id, today) flatMap { prevHigh =>
          // atomic updates, so that overlapping runs neither lose a count nor a better score
          val sel = byUserAndDay(u.id, today)
          coll.update
            .one(
              sel,
              $inc(BSONFields.runs -> 1) ++ $setOnInsert(
                BSONFields.id      -> lila.common.ThreadLocalRandom.nextString(8),
                BSONFields.score   -> 0,
                BSONFields.moves   -> 0,
                BSONFields.errors  -> 0,
                BSONFields.combo   -> 0,
                BSONFields.time    -> 0,
                BSONFields.highest -> 0,
              ),
              upsert = true,
            )
            .flatMap { _ =>
              coll.update.one(
                sel ++ $doc(BSONFields.score $lt data.score),
                $set(
                  BSONFields.score   -> data.score,
                  BSONFields.moves   -> data.moves,
                  BSONFields.errors  -> data.errors,
                  BSONFields.combo   -> data.combo,
                  BSONFields.time    -> data.time,
                  BSONFields.highest -> data.highest,
                ),
              )
            }
            .flatMap { _ =>
              val (high, newHigh) = highApi.update(u.id, today, prevHigh, data.score)
              userRepo.addStormRun(
                u.id,
                high.allTime.some.filter(prevHigh.allTime <),
              ) inject newHigh.some
            }
        }
      } else {
        if (data.time > 40) {
          if (data.score > 99) logger.warn(s"badly signed run from ${u.username} $data")
          lila.mon.storm.run
            .sign(data.signed match {
              case None              => "missing"
              case Some("")          => "empty"
              case Some("undefined") => "undefined"
              case _                 => "wrong"
            })
            .increment()
        }
        fuccess(none)
      }
    }
  }

  def history(userId: User.ID, page: Int): Fu[Paginator[StormDay]] =
    Paginator(
      adapter = new Adapter[StormDay](
        collection = coll,
        selector = byUser(userId),
        projection = none,
        sort = newestFirst,
      ),
      page,
      MaxPerPage(30),
    )

  // removes every day of the user, `delete.one` with no limit is a multi-delete
  def eraseAllFor(user: User) =
    coll.delete.one(byUser(user.id)).void

  def apiHistory(userId: User.ID, days: Int): Fu[List[StormDay]] =
    coll
      .find(byUser(userId))
      .sort(newestFirst)
      .cursor[StormDay](ReadPreference.secondaryPreferred)
      .list(days)

  private val newestFirst = $sort desc BSONFields.day
}
