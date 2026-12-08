package lila.lobby

import play.api.libs.json._

import org.joda.time.DateTime

import shogi.Mode
import shogi.format.forsyth.Sfen

import lila.game.clock.Clock
import lila.rating.RatingRange
import lila.socket.Socket.Sri
import lila.user.User

// realtime shogi, volatile
case class Hook(
    id: String,
    sri: Sri,            // owner socket sri
    sid: Option[String], // owner cookie (used to prevent multiple hooks)
    variant: Int,
    handicap: Option[String],
    clock: Clock.Config,
    mode: Int,
    color: String,
    user: Option[LobbyUser],
    ratingRange: String,
    createdAt: DateTime,
    boardApi: Boolean,
) {

  val realColor = Color orDefault color

  val realVariant = shogi.variant.Variant orDefault variant

  val realMode = Mode orDefault mode

  lazy val handicapSfen: Option[Sfen] =
    handicap.map(Sfen.apply).filter(shogi.Handicap.isHandicap(_, realVariant))

  val isAuth = user.nonEmpty

  def compatibleWith(h: Hook) =
    isAuth == h.isAuth &&
      mode == h.mode &&
      variant == h.variant &&
      handicap == h.handicap &&
      clock == h.clock &&
      (realColor compatibleWith h.realColor) &&
      ratingRangeCompatibleWith(h) && h.ratingRangeCompatibleWith(this) &&
      (userId.isEmpty || userId != h.userId)

  private def ratingRangeCompatibleWith(h: Hook) =
    realRatingRange.fold(true) { range =>
      h.rating ?? range.contains
    }

  lazy val realRatingRange: Option[RatingRange] = isAuth ?? {
    RatingRange noneIfDefault ratingRange
  }

  def userId = user.map(_.id)
  def lame   = user ?? (_.lame)

  lazy val perfType = lila.rating.PerfType.from(realVariant, hasClock = true)

  lazy val perf: Option[LobbyPerf] = user.map(_.perfAt(perfType))
  def rating: Option[Int]          = perf.map(_.rating)

  def renderFor(viewer: Sri): JsObject =
    if (viewer == sri) render + ("sri" -> JsString(sri.value)) else render

  def render: JsObject =
    Json
      .obj(
        "id"    -> id,
        "clock" -> clock.show,
        "t"     -> clock.estimateTotalSeconds,
        "i"     -> (if (clock.incrementSeconds > 0) 1 else 0),
        "b"     -> (if (clock.byoyomiSeconds > 0) 1 else 0),
        "p"     -> (if (clock.periodsTotal > 1) 1 else 0),
        "perf"  -> perfType.key,
      )
      .add("prov" -> perf.map(_.provisional).filter(identity))
      .add("u" -> user.map(_.username))
      .add("rating" -> rating)
      .add("variant" -> (!realVariant.standard).option(realVariant.key))
      .add("handicap" -> handicap)
      .add("ra" -> realMode.rated.option(1))
      .add("rr" -> (ratingRange != RatingRange.default.toString).option(ratingRange))
      .add("c" -> shogi.Color.fromName(color).map(_.name))
      .add("cc" -> user.map(_.countryCode))

}

object Hook {

  val idSize = 8

  def make(
      sri: Sri,
      variant: shogi.variant.Variant,
      handicap: Option[String],
      clock: Clock.Config,
      mode: Mode,
      color: String,
      user: Option[User],
      sid: Option[String],
      ratingRange: RatingRange,
      blocking: Set[String],
      boardApi: Boolean = false,
  ): Hook =
    new Hook(
      id = lila.common.ThreadLocalRandom nextString idSize,
      sri = sri,
      variant = variant.id,
      handicap = handicap,
      clock = clock,
      mode = mode.id,
      color = color,
      user = user map { LobbyUser.make(_, blocking) },
      sid = sid,
      ratingRange = ratingRange.toString,
      createdAt = DateTime.now,
      boardApi = boardApi,
    )
}
