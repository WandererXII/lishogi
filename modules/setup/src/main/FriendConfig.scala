package lila.setup

import shogi.Mode
import shogi.format.forsyth.Sfen

import lila.lobby.Color
import lila.rating.PerfType

case class FriendConfig(
    variant: shogi.variant.Variant,
    timeMode: TimeMode,
    time: Double,
    increment: Int,
    byoyomi: Int,
    periods: Int,
    days: Int,
    mode: Mode,
    color: Color,
    sfen: Option[Sfen],
    proMode: Boolean,
) extends HumanConfig
    with Positional {

  val strictSfen = false

  def >> = (
    variant.id,
    timeMode.id,
    time,
    increment,
    byoyomi,
    periods,
    days,
    mode.id.some,
    color.name,
    sfen.map(_.value),
    proMode.some,
  ).some

  def perfType: PerfType =
    lila.rating.PerfType.from(variant, hasClock = timeMode == TimeMode.RealTime)
}

object FriendConfig extends BaseHumanConfig {

  def from(
      v: Int,
      tm: Int,
      t: Double,
      i: Int,
      b: Int,
      p: Int,
      d: Int,
      m: Option[Int],
      c: String,
      sfen: Option[String],
      pm: Option[Boolean],
  ) = {
    val variant = shogi.variant.Variant(v) err s"Invalid game variant $v"
    new FriendConfig(
      variant = variant,
      timeMode = TimeMode(tm) err s"Invalid time mode $tm",
      time = t,
      increment = i,
      byoyomi = b,
      periods = p,
      days = d,
      mode = m.fold(Mode.default)(Mode.orDefault),
      color = Color(c) err s"Invalid color $c",
      sfen = sfen.map(readSfen(_, variant)),
      proMode = ~pm,
    )
  }
}
