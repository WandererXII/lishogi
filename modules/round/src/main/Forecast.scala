package lila.round

import java.time.Instant

import play.api.libs.json._

import shogi.format.usi.UciToUsi
import shogi.format.usi.Usi

import lila.common.Json.instantWrites
import lila.game.Game

case class Forecast(
    _id: String, // player full id
    steps: Forecast.Steps,
    date: Instant,
) {

  def apply(g: Game, lastUsi: Usi): Option[(Forecast, Usi)] =
    nextUsi(g, lastUsi) map { usi =>
      copy(
        steps = steps.collect {
          case (fst :: snd :: rest)
              if rest.nonEmpty && g.plies == fst.ply && fst.is(lastUsi) && snd.is(usi) =>
            rest
        },
        date = nowInstant,
      ) -> usi
    }
  // accept up to 30 lines of 30 moves each
  def truncate = copy(steps = steps.take(30).map(_ take 30))

  private def nextUsi(g: Game, last: Usi) =
    steps.foldLeft(none[Usi]) {
      case (None, fst :: snd :: _) if g.plies == fst.ply && fst.is(last) => snd.usiMove
      case (move, _)                                                     => move
    }
}

object Forecast {

  type Steps = List[List[Step]]

  case class Step(
      ply: Int,
      usi: String,
      sfen: String,
      check: Option[Boolean],
  ) {

    def is(move: Usi) = move.usi == usi

    def usiMove = Usi(usi).orElse(UciToUsi(usi))
  }

  implicit val forecastStepJsonFormat: OFormat[Step] = Json.format[Step]

  implicit val forecastJsonWriter: OWrites[Forecast] = Json.writes[Forecast]

  case object OutOfSync extends lila.base.LilaException {
    val message = "Forecast out of sync"
  }
}
