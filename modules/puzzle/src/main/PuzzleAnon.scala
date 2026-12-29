package lila.puzzle

import scala.concurrent.ExecutionContext
import scala.concurrent.duration._

import lila.common.ThreadLocalRandom
import lila.db.dsl._
import lila.memo.CacheApi

final class PuzzleAnon(
    colls: PuzzleColls,
    cacheApi: CacheApi,
    pathApi: PuzzlePathApi,
    countApi: PuzzleCountApi,
)(implicit ec: ExecutionContext) {

  import BsonHandlers._

  def getOneFor(theme: PuzzleTheme.Key): Fu[Option[Puzzle]] =
    pool
      .get(theme -> PuzzleDifficulty.default)
      .map(ThreadLocalRandom.oneOf)
      .mon(_.puzzle.selector.anon.time(theme.value))
      .addEffect {
        _ foreach { puzzle =>
          lila.mon.puzzle.selector.anon
            .vote(theme.value)
            .record(100 + math.round(puzzle.vote * 100))
        }
      }

  def getBatchFor(nb: Int): Fu[Vector[Puzzle]] = {
    pool get (PuzzleTheme.mix.key -> PuzzleDifficulty.default) map (_ take nb)
  }.mon(_.puzzle.selector.anon.batch(nb))

  def getBatchFor(
      theme: PuzzleTheme.Key,
      difficulty: PuzzleDifficulty,
      nb: Int,
      exclude: Set[Puzzle.Id],
  ): Fu[Vector[Puzzle]] = {
    pool get (theme -> difficulty) flatMap { puzzles =>
      if (puzzles.isEmpty && difficulty != PuzzleDifficulty.default)
        pool get (theme -> PuzzleDifficulty.default)
      else fuccess(puzzles)
    } map { puzzles =>
      ThreadLocalRandom.shuffle(puzzles.distinctBy(_.id).filterNot(p => exclude(p.id))) take nb
    }
  }.mon(_.puzzle.selector.anon.batch(nb))

  private val poolSize = 150

  private val pool =
    cacheApi[(PuzzleTheme.Key, PuzzleDifficulty), Vector[Puzzle]](
      initialCapacity = 64,
      name = "puzzle.byTheme.anon",
    ) {
      _.expireAfterWrite(1 minute)
        .buildAsyncFuture { case (theme, difficulty) =>
          countApi byTheme theme flatMap { count =>
            val tier =
              if (count > 5000 && !PuzzleDifficulty.isExtreme(difficulty)) PuzzleTier.Top
              else if (count > 2000) PuzzleTier.Good
              else PuzzleTier.All
            val delta = difficulty.ratingDelta
            val ratingRange: Range =
              if (count > 9000) (1300 + delta) to (1600 + delta)
              else if (count > 5000) (1100 + delta) to (1800 + delta)
              else 0 to 9999
            val pathSampleSize =
              if (count > 9000) 3
              else if (count > 5000) 5
              else if (count > 2000) 8
              else 15
            colls.path {
              _.aggregateList(poolSize) { framework =>
                import framework._
                Match(pathApi.select(theme, tier, ratingRange)) -> List(
                  Sample(pathSampleSize),
                  Project($doc("puzzleId" -> "$ids", "_id" -> false)),
                  Unwind("puzzleId"),
                  Sample(poolSize),
                  PipelineOperator(
                    $doc(
                      "$lookup" -> $doc(
                        "from"         -> colls.puzzle.name.value,
                        "localField"   -> "puzzleId",
                        "foreignField" -> "_id",
                        "as"           -> "puzzle",
                      ),
                    ),
                  ),
                  // drops ids whose puzzle is missing
                  Unwind("puzzle"),
                  ReplaceRootField("puzzle"),
                )
              }.map {
                _.view.flatMap(PuzzleBSONHandler.readOpt).toVector
              }
            }
          }
        }
    }
}
