package lila.setup

import shogi.format.forsyth.Sfen

import lila.game.clock.Clock
import lila.lobby.Color
import lila.rating.PerfType

final case class ApiConfig(
    variant: shogi.variant.Variant,
    clock: Option[Clock.Config],
    days: Option[Int],
    rated: Boolean,
    color: Color,
    sfen: Option[Sfen] = None,
    proMode: Boolean = false,
    acceptByToken: Option[String] = None,
) {

  val strictSfen = false

  def >> =
    (
      variant.key.some,
      clock,
      days,
      rated,
      color.name.some,
      sfen.map(_.value),
      proMode.some,
      acceptByToken,
    ).some

  def perfType: PerfType = PerfType.from(variant, hasClock = clock.isDefined)

  def validSfen =
    sfen.fold(true) { sf =>
      sf.toPosition(variant)
        .exists(_.playable(strict = strictSfen))
    }

  def validSpeed(isBot: Boolean) =
    !isBot || clock.fold(true) { c =>
      c.estimateTotalSeconds >= 60
    }

  def mode = shogi.Mode(rated)

}

object ApiConfig extends BaseHumanConfig {

  lazy val clockLimitSeconds: Set[Int] =
    Set(0, 15, 30, 45, 60, 90) ++ (2 to 180).view.map(60 *).toSet

  def from(
      v: Option[String],
      cl: Option[Clock.Config],
      d: Option[Int],
      r: Boolean,
      c: Option[String],
      sf: Option[String],
      pm: Option[Boolean],
      tok: Option[String],
  ) = {
    val variant = shogi.variant.Variant.orDefault(~v)
    new ApiConfig(
      variant = variant,
      clock = cl.filter(c => c.limitSeconds > 0 || c.hasIncrement || c.hasByoyomi),
      days = d,
      rated = r,
      color = Color.orDefault(~c),
      proMode = ~pm,
      sfen = sf.map(readSfen(_, variant)),
      acceptByToken = tok,
    )
  }
}
