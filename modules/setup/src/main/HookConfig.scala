package lila.setup

import shogi.Handicap
import shogi.Mode
import shogi.format.forsyth.Sfen

import lila.lobby.Color
import lila.lobby.Hook
import lila.lobby.Seek
import lila.rating.RatingRange
import lila.user.User

case class HookConfig(
    variant: shogi.variant.Variant,
    handicap: Option[Sfen],
    timeMode: TimeMode,
    time: Double,
    increment: Int,
    byoyomi: Int,
    periods: Int,
    days: Int,
    mode: Mode,
    color: Color,
    ratingRange: RatingRange,
) extends HumanConfig {

  def withinLimits(user: Option[User]): HookConfig =
    (
      user.map { me =>
        copy(
          ratingRange = ratingRange.withinLimits(
            rating = me.perfs(perfType).intRating,
            delta = 400,
            multipleOf = 50,
          ),
        )
      }
    ) | this

  private def perfType =
    lila.rating.PerfType.from(variant, hasClock = timeMode == TimeMode.RealTime)

  def validHandicap = handicap.forall(HookConfig.knownHandicap(variant, _).isDefined)

  private def handicapSfen = handicap.flatMap(HookConfig.knownHandicap(variant, _))

  // a handicap game needs a chosen side: the giver plays gote
  def validHandicapColor = handicap.isEmpty || color != Color.Random

  private def realMode(clock: Option[lila.game.clock.Clock.Config]) =
    if (lila.game.Game.allowRated(handicapSfen, clock, variant)) mode else Mode.Casual

  // rated lobby games always get a random colour, like the lobby form allows
  private def realColor(mode: Mode) = if (mode.rated) Color.Random else color

  def >> =
    (
      variant.id,
      handicap.map(_.value),
      timeMode.id,
      time,
      increment,
      byoyomi,
      periods,
      days,
      mode.id.some,
      ratingRange.toString.some,
      color.name,
    ).some

  def hook(
      sri: lila.socket.Socket.Sri,
      user: Option[User],
      sid: Option[String],
      blocking: Set[String],
  ): Either[Hook, Option[Seek]] =
    timeMode match {
      case TimeMode.RealTime =>
        val clock    = justMakeClock
        val gameMode = realMode(clock.some)
        Left(
          Hook.make(
            sri = sri,
            variant = variant,
            handicap = handicapSfen.map(_.value),
            clock = clock,
            mode = gameMode,
            color = realColor(gameMode).name,
            user = user,
            blocking = blocking,
            sid = sid,
            ratingRange = ratingRange,
          ),
        )
      case _ =>
        val gameMode = realMode(none)
        Right(user map { u =>
          Seek.make(
            variant = variant,
            handicap = handicapSfen.map(_.value),
            daysPerTurn = makeDaysPerTurn,
            mode = gameMode,
            color = realColor(gameMode).name,
            user = u,
            blocking = blocking,
            ratingRange = ratingRange,
          )
        })
    }

  def noRatedUnlimited = mode.casual || hasClock || makeDaysPerTurn.isDefined

  // side: the player's colour in the finished game, kept for a handicap rematch
  def updateFrom(game: lila.game.Game, side: Option[shogi.Color]) = {
    val handicap = game.initialSfen.flatMap(HookConfig.knownHandicap(game.variant, _))
    copy(
      variant = game.variant,
      timeMode = TimeMode ofGame game,
      time = game.clock.map(_.limitInMinutes) | time,
      increment = game.clock.map(_.incrementSeconds) | increment,
      byoyomi = game.clock.map(_.byoyomiSeconds) | byoyomi,
      periods = game.clock.map(_.periodsTotal) | periods,
      days = game.daysPerTurn | days,
      mode = game.mode,
      handicap = handicap,
      color = if (handicap.isDefined) side.fold(color)(_.fold(Color.Sente, Color.Gote)) else color,
    )
  }

  // deltas around the user's rating in this hook's perf
  def withRatingRange(user: Option[User], deltas: Option[String]) =
    (for {
      me    <- user
      str   <- deltas
      range <- RatingRange(me.perfs(perfType).intRating, str)
    } yield copy(ratingRange = range)) | this
}

object HookConfig extends BaseHumanConfig {

  // the canonical SFEN of a known handicap of the variant, so equal handicaps compare equal
  def knownHandicap(variant: shogi.variant.Variant, sfen: Sfen): Option[Sfen] =
    Handicap.allByVariant.get(variant).flatMap(_.find(_.sfen.truncate == sfen.truncate)).map(_.sfen)

  def from(
      v: Int,
      h: Option[String],
      tm: Int,
      t: Double,
      i: Int,
      b: Int,
      p: Int,
      d: Int,
      m: Option[Int],
      e: Option[String],
      c: String,
  ) = {
    val realMode = m.fold(Mode.default)(Mode.orDefault)
    val variant  = shogi.variant.Variant(v) err s"Invalid game variant $v"
    new HookConfig(
      variant = variant,
      handicap = h.map(Sfen.apply),
      timeMode = TimeMode(tm) err s"Invalid time mode $tm",
      time = t,
      increment = i,
      byoyomi = b,
      periods = p,
      days = d,
      mode = realMode,
      ratingRange = e.fold(RatingRange.default)(RatingRange.orDefault),
      color = Color(c) err s"Invalid color $c",
    )
  }

  val default = HookConfig(
    variant = variantDefault,
    handicap = none,
    timeMode = TimeMode.RealTime,
    time = 5d,
    increment = 0,
    byoyomi = 10,
    periods = 1,
    days = 2,
    mode = Mode.default,
    ratingRange = RatingRange.default,
    color = Color.default,
  )

  import lila.db.BSON
  import lila.db.dsl._

  implicit private[setup] val hookConfigBSONHandler: BSON[HookConfig] = new BSON[HookConfig] {

    def reads(r: BSON.Reader): HookConfig =
      HookConfig(
        variant = shogi.variant.Variant orDefault (r int "v"),
        handicap = r.strO("h").map(Sfen.apply),
        timeMode = TimeMode orDefault (r int "tm"),
        time = r double "t",
        increment = r int "i",
        byoyomi = r intD "b",
        periods = r intD "p",
        days = r int "d",
        mode = Mode orDefault (r int "m"),
        color = Color.Random,
        ratingRange = r strO "e" flatMap RatingRange.apply getOrElse RatingRange.default,
      )

    def writes(w: BSON.Writer, o: HookConfig) =
      $doc(
        "v"  -> o.variant.id,
        "h"  -> o.handicap.map(_.value),
        "tm" -> o.timeMode.id,
        "t"  -> o.time,
        "i"  -> o.increment,
        "b"  -> o.byoyomi,
        "p"  -> o.periods,
        "d"  -> o.days,
        "m"  -> o.mode.id,
        "e"  -> o.ratingRange.toString,
      )
  }
}
