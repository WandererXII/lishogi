package lila.setup

import shogi.format.forsyth.Sfen

import lila.game.clock.Clock
import lila.rating.PerfType

final case class OpenConfig(
    variant: shogi.variant.Variant,
    clock: Option[Clock.Config],
    days: Option[Int],
    rated: Boolean,
    sfen: Option[Sfen] = None,
    proMode: Boolean = false,
) {

  val strictSfen = false

  def >> = (variant.key.some, clock, days, rated, sfen.map(_.value), proMode.some).some

  def perfType: PerfType = PerfType.from(variant, hasClock = clock.isDefined)

  def validSfen =
    sfen.fold(true) { sf =>
      sf.toPosition(variant)
        .exists(_.playable(strict = strictSfen))
    }

}

object OpenConfig extends BaseConfig {

  def from(
      v: Option[String],
      cl: Option[Clock.Config],
      days: Option[Int],
      rated: Boolean,
      sf: Option[String],
      pm: Option[Boolean],
  ) = {
    val variant = shogi.variant.Variant.orDefault(~v)
    new OpenConfig(
      variant = variant,
      clock = cl.filter(c => c.limitSeconds > 0 || c.hasIncrement || c.hasByoyomi),
      days = days,
      rated = rated,
      sfen = sf.map(readSfen(_, variant)),
      proMode = ~pm,
    )
  }
}
