package lila.puzzle

import scala.concurrent.duration._

import play.api.libs.json._

import akka.stream.scaladsl._
import org.joda.time.DateTime
import reactivemongo.akkastream.cursorProducer
import reactivemongo.api.ReadPreference

import lila.common.Json.jodaWrites
import lila.common.config.MaxPerSecond
import lila.db.dsl._
import lila.user.User

final class PuzzleActivity(
    colls: PuzzleColls,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    system: akka.actor.ActorSystem,
) {

  import BsonHandlers._
  import JsonView._
  import PuzzleActivity._

  def stream(config: Config): Source[String, _] =
    Source futureSource {
      colls.round.map {
        _.find(
          $doc(PuzzleRound.BSONFields.user -> config.user.id) ++
            config.before.?? { before => $doc(PuzzleRound.BSONFields.date $lt before) },
        )
          .sort($sort desc PuzzleRound.BSONFields.date)
          .batchSize(config.perSecond.value)
          .cursor[PuzzleRound](ReadPreference.secondaryPreferred)
          .documentSource(config.max | Int.MaxValue)
          .grouped(config.perSecond.value)
          .throttle(1, 1 second)
          .mapAsync(1)(enrich)
          .mapConcat(identity)
          .map { json =>
            s"${Json.stringify(json)}\n"
          }
      }
    }

  private def enrich(rounds: Seq[PuzzleRound]): Fu[Seq[JsObject]] =
    colls.puzzle {
      _.list[Bdoc]($inIds(rounds.map(_.id.puzzleId))) map { docs =>
        val puzzles = docs.flatMap(PuzzleBSONHandler.readOpt).map(p => p.id -> p).toMap
        rounds flatMap { round =>
          puzzles get round.id.puzzleId map { puzzle =>
            Json
              .obj(
                "id"           -> round.id.puzzleId,
                "date"         -> round.date,
                "win"          -> round.win,
                "puzzleRating" -> puzzle.glicko.rating.toInt,
                "sfen"         -> puzzle.sfenAfterInitialMove.value,
              )
              .add("lastUsi" -> puzzle.lastUsi.some.filter(_.nonEmpty))
          }
        }
      }
    }
}

object PuzzleActivity {

  case class Config(
      user: User,
      max: Option[Int] = None,
      before: Option[DateTime] = None,
      perSecond: MaxPerSecond,
  )
}
