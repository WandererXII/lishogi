package lila.puzzle

import scala.concurrent.duration._

import cats.implicits._

import shogi.format.forsyth.Sfen
import shogi.format.usi.Usi

import lila.common.config.MaxPerPage
import lila.common.paginator.Paginator
import lila.db.dsl._
import lila.db.paginator.Adapter
import lila.user.User

final class PuzzleApi(
    colls: PuzzleColls,
    trustApi: PuzzleTrustApi,
    countApi: PuzzleCountApi,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    system: akka.actor.ActorSystem,
) {

  import BsonHandlers._
  import Puzzle.{ BSONFields => F }

  object puzzle {

    def find(id: Puzzle.Id): Fu[Option[Puzzle]] =
      colls.puzzle(_.byId[Puzzle](id.value))

    def exists(id: Puzzle.Id): Fu[Boolean] =
      colls.puzzle(_.exists($id(id)))

    def existsBySfen(sfen: Sfen): Fu[Boolean] =
      colls.puzzle(_.exists($doc(F.sfen $startsWith sfen.value)))

    def fromGame(gameId: lila.game.Game.ID): Fu[List[Puzzle]] =
      colls.puzzle(_.list[Puzzle]($doc(F.gameId -> gameId), 5))

    def downvoteToDeletion(id: Puzzle.Id): Funit =
      colls
        .puzzle(
          _.update.one(
            $id(id.value),
            $set(
              F.voteDown -> 9999,
              F.vote     -> -1f,
              F.deleted  -> true,
            ),
          ),
        )
        .void

    def of(user: User, page: Int): Fu[Paginator[Puzzle]] =
      colls.puzzle { coll =>
        Paginator(
          adapter = new Adapter[Puzzle](
            collection = coll,
            selector = $doc(F.users -> user.id),
            projection = none,
            sort = $doc(s"${F.glicko}.r" -> -1, F.id -> 1),
          ),
          page,
          MaxPerPage(30),
        )
      }

    def submitted(user: User, page: Int): Fu[Paginator[Puzzle]] =
      colls.puzzle { coll =>
        Paginator(
          adapter = new Adapter[Puzzle](
            collection = coll,
            selector = $doc(Puzzle.BSONFields.submittedBy -> user.id),
            projection = none,
            sort = $doc(F.plays -> -1, F.id -> 1),
          ),
          page,
          MaxPerPage(15),
        )
      }
  }

  object report {
    // a user's repeat report of a puzzle they already have an open report for is dropped
    def create(
        puzzle: Puzzle.Id,
        text: Option[String],
        by: User.ID,
    ): Funit =
      colls.report { coll =>
        coll.exists($doc("puzzle" -> puzzle.value, "by" -> by, "closed" -> false)) flatMap {
          case true => funit
          case false =>
            coll.insert
              .one(
                PuzzleReport(
                  puzzle,
                  text,
                  by,
                ),
              )
              .void
        }
      }

    // returns the report if it exists
    def close(id: String, value: Boolean): Fu[Option[PuzzleReport]] =
      colls.report { coll =>
        coll.byId[PuzzleReport](id) flatMap {
          _ ?? { report =>
            coll.updateField($id(id), "closed", value) inject report.some
          }
        }
      }

    def list(page: Int, closed: Boolean): Fu[Paginator[PuzzleReport]] =
      colls.report { coll =>
        Paginator(
          adapter = new Adapter[PuzzleReport](
            collection = coll,
            selector = $doc("closed" -> closed),
            projection = none,
            sort = $sort desc "date",
          ),
          page,
          MaxPerPage(20),
        )
      }

    def ofPuzzle(puzzleId: Puzzle.Id, page: Int): Fu[Paginator[PuzzleReport]] =
      colls.report { coll =>
        Paginator(
          adapter = new Adapter[PuzzleReport](
            collection = coll,
            selector = $doc("puzzle" -> puzzleId.value),
            projection = none,
            sort = $sort desc "date",
          ),
          page,
          MaxPerPage(20),
        )
      }

    def countUnclosed: Fu[Int] =
      colls.report(_.countSel($doc("closed" -> false)))

  }

  object round {

    def find(user: User, puzzleId: Puzzle.Id): Fu[Option[PuzzleRound]] =
      colls.round(_.byId[PuzzleRound](PuzzleRound.Id(user.id, puzzleId).toString))

    def exists(user: User, puzzleId: Puzzle.Id): Fu[Boolean] =
      colls.round(_.exists($id(PuzzleRound.Id(user.id, puzzleId).toString)))

    def upsert(r: PuzzleRound, theme: PuzzleTheme.Key): Funit = {
      import PuzzleRound.{ BSONFields => F }
      val playedTheme = theme.some.filter(_ != PuzzleTheme.mix.key)
      val update = $set(
        F.win     -> r.win,
        F.fixedAt -> r.fixedAt,
        F.date    -> r.date,
        F.user    -> r.id.userId,
        F.theme   -> playedTheme,
      ) ++ $unset(
        List(
          r.fixedAt.isEmpty option F.fixedAt,
          playedTheme.isEmpty option F.theme,
        ).flatten,
      )
      colls.round(_.update.one($id(r.id), update, upsert = true)).void
    }
  }

  object vote {

    private val sequencer =
      new lila.hub.DuctSequencers(
        maxSize = 16,
        expiration = 5 minutes,
        timeout = 3 seconds,
        name = "puzzle.vote",
      )

    // false if the user has no stored round for this puzzle (e.g. casual), so nothing to vote on
    def update(id: Puzzle.Id, user: User, vote: Boolean): Fu[Boolean] =
      sequencer(id.value) {
        round
          .find(user, id)
          .flatMap {
            _.fold(fuFalse) { prevRound =>
              trustApi.vote(user, prevRound, vote) flatMap {
                _ ?? { weight =>
                  val voteValue = (if (vote) 1 else -1) * weight
                  lila.mon.puzzle.vote(vote, prevRound.win).increment()
                  updatePuzzle(id, voteValue, prevRound.vote) zip
                    colls.round {
                      _.updateField($id(prevRound.id), PuzzleRound.BSONFields.vote, voteValue)
                    } void
                }
              } inject true
            }
          }
      }

    private def updatePuzzle(puzzleId: Puzzle.Id, newVote: Int, prevVote: Option[Int]): Funit =
      colls.puzzle { coll =>
        import Puzzle.{ BSONFields => F }
        coll.one[Bdoc](
          $id(puzzleId.value),
          $doc(F.voteUp -> true, F.voteDown -> true, F.id -> false).some,
        ) flatMap {
          _ ?? { doc =>
            val prevUp   = ~doc.int(F.voteUp)
            val prevDown = ~doc.int(F.voteDown)
            val up       = prevUp + ~newVote.some.filter(0 <) - ~prevVote.filter(0 <)
            val down     = prevDown - ~newVote.some.filter(0 >) + ~prevVote.filter(0 >)
            coll.update
              .one(
                $id(puzzleId.value),
                $set(
                  F.voteUp   -> up,
                  F.voteDown -> down,
                  F.vote     -> ((up - down).toFloat / ((up + down) atLeast 1)),
                ),
              )
              .void
          }
        }
      }
  }

  object theme {

    def categorizedWithCount: Fu[List[(lila.i18n.I18nKey, List[PuzzleTheme.WithCount])]] =
      countApi.countsByTheme map { counts =>
        PuzzleTheme.categorized.map { case (cat, puzzles) =>
          cat -> puzzles.map { pt =>
            PuzzleTheme.WithCount(pt, counts.getOrElse(pt.key, 0))
          }
        }
      }

    // sequenced so that quick votes on several themes don't overwrite each other's `t`
    private val sequencer =
      new lila.hub.DuctSequencers(
        maxSize = 16,
        expiration = 5 minutes,
        timeout = 3 seconds,
        name = "puzzle.themeVote",
      )

    // false if the user has no stored round for this puzzle (e.g. casual), so nothing to vote on
    def vote(
        user: User,
        id: Puzzle.Id,
        theme: PuzzleTheme.Key,
        vote: Option[Boolean],
    ): Fu[Boolean] =
      sequencer(PuzzleRound.Id(user.id, id).toString) {
        voteNow(user, id, theme, vote)
      }

    private def voteNow(
        user: User,
        id: Puzzle.Id,
        theme: PuzzleTheme.Key,
        vote: Option[Boolean],
    ): Fu[Boolean] =
      round.find(user, id) flatMap {
        _.fold(fuFalse) { round =>
          round.themeVote(theme, vote) ?? { newThemes =>
            import PuzzleRound.{ BSONFields => F }
            val update =
              if (newThemes.isEmpty || !PuzzleRound.themesLookSane(newThemes))
                fuccess($unset(F.themes, F.puzzle).some)
              else
                vote match {
                  case None =>
                    fuccess(
                      $set(
                        F.themes -> newThemes,
                      ).some,
                    )
                  case Some(_) =>
                    trustApi.theme(user) map2 { weight =>
                      $set(
                        F.themes -> newThemes,
                        F.puzzle -> id,
                        F.weight -> weight,
                      )
                    }
                }
            update flatMap {
              _ ?? { up =>
                lila.mon.puzzle.voteTheme(theme.value, vote, round.win).increment()
                colls.round(_.update.one($id(round.id), up)) zip
                  colls.puzzle(
                    _.updateField($id(round.id.puzzleId), Puzzle.BSONFields.dirty, true),
                  ) void
              }
            }
          } inject true
        }
      }
  }

  object casual {

    private val store = new lila.memo.ExpireSetMemo(30 minutes)

    private def key(user: User, id: Puzzle.Id) = s"${user.id}:${id}"

    def set(user: User, id: Puzzle.Id) = store.put(key(user, id))

    def apply(user: User, id: Puzzle.Id) = store.get(key(user, id))
  }

  object submissions {

    def addNew(
        sfen: Sfen,
        line: List[Usi],
        themes: List[String],
        source: Either[Option[String], lila.game.Game.ID],
        submittedBy: Option[String],
        users: List[User.ID] = Nil, // players of the source game
    ): Fu[Option[Puzzle.Id]] = {
      val validated = for {
        position <- sfen.toPosition(shogi.variant.Standard)
        validSfen = position.toSfen
        result    = shogi.Replay.fromUsi(line, validSfen.some, shogi.variant.Standard).valid
        validLine <- line.toNel.ifTrue(result.isValid)
      } yield ((validSfen, validLine))

      validated ?? { case (validSfen, validLine) =>
        alreadyExistsOrSimilar(validSfen, source.toOption) flatMap { exists =>
          !exists ?? (for {
            id <- makeId
            puzzle = Puzzle(
              id = id,
              sfen = validSfen,
              line = validLine,
              glicko = Puzzle.glickoDefault(validLine.size),
              plays = 0,
              vote = 0.95f,
              gameId = source.toOption,
              themes = themes.flatMap(PuzzleTheme.find).map(_.key).toSet,
              author = source.left.toOption.flatten,
              description = None,
              submittedBy = submittedBy,
            )
            _ <- colls.puzzle(_.insert.one(puzzle))
            _ <- colls.puzzle(
              _.update.one(
                $id(puzzle.id),
                $set(
                  Puzzle.BSONFields.voteUp   -> 10,
                  Puzzle.BSONFields.voteDown -> 0,
                  "gen"                      -> "puz1", // for easier deletion if necessary
                  Puzzle.BSONFields.users    -> users.distinct.some.filter(_.nonEmpty),
                ),
              ),
            )
          } yield (puzzle.id.some))
        }
      }
    }

    private def alreadyExistsOrSimilar(sfen: Sfen, gameId: Option[lila.game.Game.ID]): Fu[Boolean] =
      puzzle.existsBySfen(sfen.truncate) >>| gameId ?? { gid =>
        puzzle
          .fromGame(gid)
          .map(_.exists(p => Math.abs(~p.sfen.stepNumber - ~sfen.stepNumber) < 8))
      }

    private def makeId: Fu[Puzzle.Id] = {
      val id = Puzzle.Id(lila.common.ThreadLocalRandom nextString 5)
      puzzle.exists(id).flatMap {
        case true  => makeId
        case false => fuccess(id)
      }
    }

  }
}
