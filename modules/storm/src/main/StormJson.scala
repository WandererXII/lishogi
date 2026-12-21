package lila.storm

import play.api.libs.json._

import org.joda.time.format.DateTimeFormat

import lila.common.Json._
import lila.user.User

final class StormJson(sign: StormSign) {

  import StormJson._

  def apply(puzzles: List[StormPuzzle], user: Option[User]): JsObject = Json
    .obj(
      "puzzles"      -> puzzles,
      "notAnExploit" -> StormForm.notAnExploit,
    )
    .add("key" -> user.map(sign.getPrev))

  def pref(p: lila.pref.Pref) =
    Json.obj(
      "coords"             -> p.coords,
      "destination"        -> p.destination,
      "dropDestination"    -> p.dropDestination,
      "moveEvent"          -> p.moveEvent,
      "highlightLastDests" -> p.highlightLastDests,
      "highlightCheck"     -> p.highlightCheck,
      "squareOverlay"      -> p.squareOverlay,
      "resizeHandle"       -> p.resizeHandle,
    )

  def recorded(saved: Option[Option[StormHigh.NewHigh]]) =
    Json
      .obj("saved" -> saved.isDefined)
      .add("newHigh" -> saved.flatten.map { nh =>
        Json.obj(
          "key"  -> nh.key,
          "prev" -> nh.previous,
        )
      })

  def apiDashboard(high: StormHigh, days: List[StormDay]) = Json.obj(
    "high" -> high,
    "days" -> days,
  )

}

object StormJson {

  import lila.puzzle.JsonView.puzzleIdWrites

  implicit val highWrites: OWrites[StormHigh] = Json.writes[StormHigh]

  private val dateFormat = DateTimeFormat forPattern "Y/M/d"

  // same shape as before: the date as `_id`, the user and the document id are not exposed
  implicit val dayWrites: OWrites[StormDay] = OWrites { d =>
    Json.obj(
      "_id"     -> dateFormat.print(d.day.toDate),
      "score"   -> d.score,
      "moves"   -> d.moves,
      "errors"  -> d.errors,
      "combo"   -> d.combo,
      "time"    -> d.time,
      "highest" -> d.highest,
      "runs"    -> d.runs,
    )
  }

  implicit val puzzleWrites: OWrites[StormPuzzle] = OWrites { p =>
    Json
      .obj(
        "id"     -> p.id,
        "sfen"   -> p.sfen,
        "line"   -> p.line.toList.map(_.usi).mkString(" "),
        "rating" -> p.rating,
      )
      .add("lastUsi" -> p.lastUsi.map(_.usi))
  }
}
