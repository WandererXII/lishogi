package lila.puzzle

import scala.concurrent.ExecutionContext

import lila.common.ThreadLocalRandom
import lila.db.dsl._
import lila.user.User

// mobile app
final class PuzzleBatch(colls: PuzzleColls, anonApi: PuzzleAnon, pathApi: PuzzlePathApi)(implicit
    ec: ExecutionContext,
) {

  import BsonHandlers._

  def calculateMax(user: Option[User], theme: PuzzleTheme): Int =
    user.fold(3) { u =>
      val base =
        if (u.perfs.puzzle.established) 16
        else 6
      if (theme == PuzzleTheme.mix) base else base / 2
    }

  def nextFor(user: Option[User], theme: PuzzleTheme): Fu[Vector[Puzzle]] = {
    val nb = calculateMax(user, theme)
    user match {
      case None => anonApi.getBatchFor(nb)
      case Some(user) =>
        {
          val tier =
            if (user.perfs.puzzle.nb > 500) PuzzleTier.Good
            else PuzzleTier.Top
          pathApi.nextFor(
            user,
            theme.key,
            tier,
            PuzzleDifficulty.Normal,
            Set.empty,
          ) orFail
            s"No puzzle path for ${user.id} $tier" flatMap { pathId =>
              colls.path {
                _.aggregateList(nb) { framework =>
                  import framework._
                  Match($id(pathId)) -> List(
                    Project($doc("puzzleId" -> "$ids", "_id" -> false)),
                    Unwind("puzzleId"),
                    Sample(nb),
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
        }.mon(_.puzzle.selector.user.batch(nb = nb))
    }
  }

  def select(
      user: Option[User],
      theme: PuzzleTheme,
      difficulty: PuzzleDifficulty,
      nb: Int,
      exclude: Set[Puzzle.Id] = Set.empty,
  ): Fu[Vector[Puzzle]] =
    user.fold(anonApi.getBatchFor(theme.key, difficulty, nb, exclude)) { u =>
      selectForUser(u, theme.key, difficulty, nb, exclude).mon(
        _.puzzle.selector.user.batch(nb = nb),
      )
    }

  private val maxPaths = 4

  // unplayed puzzles, from more paths if one has not enough.
  // Played ones only if there is nothing else, so that small themes can still be practised
  private def selectForUser(
      user: User,
      theme: PuzzleTheme.Key,
      difficulty: PuzzleDifficulty,
      nb: Int,
      exclude: Set[Puzzle.Id],
  ): Fu[Vector[Puzzle]] = {
    val tier =
      if (user.perfs.puzzle.nb > 500) PuzzleTier.Good
      else PuzzleTier.Top

    def go(
        seenPaths: Set[PuzzlePath.Id],
        unplayed: Set[Puzzle.Id],
        played: Set[Puzzle.Id],
    ): Fu[Set[Puzzle.Id]] = {
      def result = if (unplayed.nonEmpty) unplayed else played
      if (unplayed.sizeIs >= nb || seenPaths.sizeIs >= maxPaths) fuccess(result)
      else
        pathApi.nextFor(user, theme, tier, difficulty, seenPaths) flatMap {
          _.filterNot(seenPaths.contains).fold(fuccess(result)) { pathId =>
            for {
              ids       <- idsOfPath(pathId).dmap(_.filterNot(exclude.contains))
              playedIds <- playedAmong(user, ids)
              res <- go(
                seenPaths + pathId,
                unplayed ++ ids.filterNot(playedIds.contains),
                played ++ playedIds,
              )
            } yield res
          }
        }
    }

    go(Set.empty, Set.empty, Set.empty) flatMap { ids =>
      byIds(ThreadLocalRandom.shuffle(ids.toVector) take nb)
    }
  }

  private def idsOfPath(id: PuzzlePath.Id): Fu[List[Puzzle.Id]] =
    colls.path(_.primitiveOne[List[Puzzle.Id]]($id(id), "ids")).dmap(~_)

  private def playedAmong(user: User, ids: List[Puzzle.Id]): Fu[Set[Puzzle.Id]] =
    colls
      .round {
        _.primitive[PuzzleRound.Id]($inIds(ids.map(PuzzleRound.Id(user.id, _))), "_id")
      }
      .dmap(_.map(_.puzzleId).toSet)

  private def byIds(ids: Vector[Puzzle.Id]): Fu[Vector[Puzzle]] =
    colls.puzzle(_.list[Bdoc]($inIds(ids))) map {
      _.view.flatMap(PuzzleBSONHandler.readOpt).toVector
    }
}
