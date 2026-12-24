package lila.setup

import scala.util.chaining._

import shogi.format.forsyth.Sfen

import lila.game.EngineConfig
import lila.game.Game
import lila.game.Player
import lila.game.Pov
import lila.game.Source
import lila.lobby.Color
import lila.user.User

case class AiConfig(
    variant: shogi.variant.Variant,
    timeMode: TimeMode,
    time: Double,
    increment: Int,
    byoyomi: Int,
    periods: Int,
    days: Int,
    level: Int,
    color: Color,
    sfen: Option[Sfen] = None,
) extends Config
    with Positional {

  val strictSfen = true

  def >> = (
    variant.id,
    timeMode.id,
    time,
    increment,
    byoyomi,
    periods,
    days,
    level,
    color.name,
    sfen.map(_.value),
  ).some

  def game(user: Option[User]) =
    makePosition pipe { position =>
      val perfType = lila.rating.PerfType.from(
        position.variant,
        hasClock = timeMode == TimeMode.RealTime,
      )
      Game
        .make(
          position = position,
          clock = makeClock.map(_.toClock(position.color)),
          initialSfen = sfen,
          sentePlayer = creatorColor.fold(
            Player.make(shogi.Sente, user, perfType),
            Player.make(shogi.Sente, EngineConfig(sfen, position.variant, level).some),
          ),
          gotePlayer = creatorColor.fold(
            Player.make(shogi.Gote, EngineConfig(sfen, position.variant, level).some),
            Player.make(shogi.Gote, user, perfType),
          ),
          mode = shogi.Mode.Casual,
          proMode = false,
          source =
            if (sfen.filterNot(_.initialOf(variant)).isDefined) Source.Position else Source.Ai,
          daysPerTurn = makeDaysPerTurn,
          notationImport = None,
        )
        .sloppy
    } start

  def pov(user: Option[User]) = Pov(game(user), creatorColor)

  def validLevel(isBot: Boolean) =
    !isBot || level < 10
}

object AiConfig extends BaseConfig {

  def from(
      v: Int,
      tm: Int,
      t: Double,
      i: Int,
      b: Int,
      p: Int,
      d: Int,
      level: Int,
      c: String,
      sfen: Option[String],
  ) = {
    val variant = shogi.variant.Variant(v) err "Invalid game variant " + v
    new AiConfig(
      variant = variant,
      timeMode = TimeMode(tm) err s"Invalid time mode $tm",
      time = t,
      increment = i,
      byoyomi = b,
      periods = p,
      days = d,
      level = level,
      color = Color(c) err "Invalid color " + c,
      sfen = sfen.map(readSfen(_, variant)),
    )
  }

  val levels = (1 to 10).toList
}
