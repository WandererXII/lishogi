package lila.storm

import reactivemongo.api.bson._

import shogi.format.forsyth.Sfen
import shogi.format.usi.UciToUsi
import shogi.format.usi.Usi

import lila.common.Day
import lila.db.dsl._
import lila.puzzle.Puzzle

private object StormBsonHandlers {

  import lila.puzzle.BsonHandlers.PuzzleIdBSONHandler

  implicit val StormPuzzleBSONReader: BSONDocumentReader[StormPuzzle] =
    new BSONDocumentReader[StormPuzzle] {
      def readDocument(r: BSONDocument) = for {
        id      <- r.getAsTry[Puzzle.Id](Puzzle.BSONFields.id)
        sfen    <- r.getAsTry[Sfen](Puzzle.BSONFields.sfen)
        lineStr <- r.getAsTry[String](Puzzle.BSONFields.line)
        line <- lineStr
          .split(' ')
          .toList
          .flatMap(m => Usi.apply(m).orElse(UciToUsi.apply(m)))
          .toNel
          .toTry("Empty move list?!")
        rating <- r.getAsTry[Int]("rating")
        // game puzzles: sfen is before the opponent's move `line.head`, serve them like tsume
        puzzle <- r
          .getAsOpt[String](Puzzle.BSONFields.gameId)
          .fold(StormPuzzle(id, sfen, line, rating, none).some) { _ =>
            for {
              pos      <- sfen.toPosition(shogi.variant.Standard)
              after    <- pos(line.head).toOption
              solution <- line.tail.toNel
            } yield StormPuzzle(
              id,
              after.toSfenWithoutMoveNumber,
              solution,
              rating,
              line.head.some,
            )
          }
          .toTry(s"Invalid game puzzle line ${id.value}")
      } yield puzzle
    }

  implicit val stormDayBSONHandler: lila.db.BSON[StormDay] = new lila.db.BSON[StormDay] {

    import StormDay.BSONFields._

    def reads(r: lila.db.BSON.Reader) =
      StormDay(
        _id = r.str(id),
        userId = r.str(userId),
        day = Day(r.int(day)),
        score = r.int(score),
        moves = r.int(moves),
        errors = r.int(errors),
        combo = r.int(combo),
        time = r.int(time),
        highest = r.int(highest),
        runs = r.int(runs),
      )

    def writes(w: lila.db.BSON.Writer, o: StormDay) =
      BSONDocument(
        id      -> o._id,
        userId  -> o.userId,
        day     -> o.day.value,
        score   -> o.score,
        moves   -> o.moves,
        errors  -> o.errors,
        combo   -> o.combo,
        time    -> o.time,
        highest -> o.highest,
        runs    -> o.runs,
      )
  }
}
