package lila.puzzle

import scala.concurrent.ExecutionContext
import scala.concurrent.duration._
import scala.util.chaining._

import org.joda.time.DateTime
import reactivemongo.api.bson.BSONNull

import lila.db.dsl._
import lila.memo.CacheApi
import lila.user.User

case class PuzzleReplay(
    days: PuzzleDashboard.Days,
    theme: PuzzleTheme.Key,
    nb: Int,
    remaining: Vector[Puzzle.Id],
) {

  def i = nb - remaining.size

  def step = copy(remaining = remaining drop 1)
}

final class PuzzleReplayApi(
    colls: PuzzleColls,
    cacheApi: CacheApi,
)(implicit ec: ExecutionContext) {

  import BsonHandlers._

  private val maxPuzzles = 100

  private val replays = cacheApi.notLoading[User.ID, PuzzleReplay](512, "puzzle.replay")(
    _.expireAfterWrite(1 hour).buildAsync(),
  )

  def apply(
      user: User,
      maybeDays: Option[PuzzleDashboard.Days],
      theme: PuzzleTheme.Key,
  ): Fu[Option[(Puzzle, PuzzleReplay)]] =
    maybeDays map { days =>
      replays.getFuture(user.id, _ => createReplayFor(user, days, theme)) flatMap { current =>
        if (current.days == days && current.theme == theme && current.remaining.nonEmpty)
          fuccess(current)
        else createReplayFor(user, days, theme) tap { replays.put(user.id, _) }
      } flatMap { replay =>
        replay.remaining.headOption ?? { id =>
          colls.puzzle(_.byId[Puzzle](id.value)) map2 (_ -> replay)
        }
      }
    } getOrElse fuccess(None)

  // not cached: the app reports its solutions without a replay
  def current(
      user: User,
      days: PuzzleDashboard.Days,
      theme: PuzzleTheme.Key,
  ): Fu[PuzzleReplay] = createReplayFor(user, days, theme)

  def onComplete(round: PuzzleRound, days: PuzzleDashboard.Days, theme: PuzzleTheme.Key): Funit =
    replays.getIfPresent(round.userId) ?? {
      _ map { replay =>
        if (replay.days == days && replay.theme == theme)
          replays.put(round.userId, fuccess(replay.step))
      }
    }

  private def createReplayFor(
      user: User,
      days: PuzzleDashboard.Days,
      theme: PuzzleTheme.Key,
  ): Fu[PuzzleReplay] =
    colls
      .round {
        _.aggregateOne() { framework =>
          import framework._
          Match(
            $doc(
              PuzzleRound.BSONFields.user -> user.id,
              PuzzleRound.BSONFields.date $gt DateTime.now.minusDays(days),
              PuzzleRound.BSONFields.win $ne true,
            ),
          ) -> List(
            Sort(Ascending(PuzzleRound.BSONFields.date)),
            PipelineOperator(
              $doc(
                "$lookup" -> $doc(
                  "from" -> colls.puzzle.name.value,
                  "as"   -> "puzzle",
                  "let" -> $doc(
                    "pid" -> $doc("$arrayElemAt" -> $arr($doc("$split" -> $arr("$_id", ":")), 1)),
                  ),
                  "pipeline" -> $arr(
                    $doc(
                      "$match" -> $doc(
                        "$expr" -> {
                          if (theme == PuzzleTheme.mix.key) $doc("$eq" -> $arr("$_id", "$$pid"))
                          else
                            $doc(
                              "$and" -> $arr(
                                $doc("$eq" -> $arr("$_id", "$$pid")),
                                $doc("$in" -> $arr(theme, s"$$${Puzzle.BSONFields.themes}")),
                              ),
                            )
                        },
                      ),
                    ),
                    $doc("$project" -> $doc("_id" -> true)),
                  ),
                ),
              ),
            ),
            Unwind("puzzle"),
            Limit(maxPuzzles),
            Group(BSONNull)("ids" -> PushField("puzzle._id")),
          )
        }
      }
      .map {
        ~_.flatMap(_.getAsOpt[Vector[Puzzle.Id]]("ids"))
      } map { ids =>
      PuzzleReplay(days, theme, ids.size, ids)
    }

}
