package lila.api

import shogi.Gote
import shogi.Sente
import shogi.format.usi.Usi
import shogi.variant.Standard

import lila.game.Game
import lila.game.Player
import lila.game.Source
import lila.game.clock.Clock
import lila.game.clock.LagMetrics
import lila.game.clock.Timestamp
import lila.game.clock.Timestamper

object ApiTestGames {

  class Time(var millis: Long = 1000000L) extends Timestamper {
    def now                        = Timestamp(millis)
    def advance(centis: Int): Unit = millis += centis * 10L
  }

  val moves20 =
    "7g7f 3c3d 2g2f 8c8d 2f2e 8d8e 6i7h 4a3b 2e2d 2c2d 2h2d P*2c 2d2f 7a7b 3i3h 3a4b 1g1f 1c1d 5i5h 5a4a"
      .split(' ')
      .toList

  def make(senteUser: String = "sente", goteUser: String = "gote"): Game = {
    val time = new Time
    val pos  = shogi.Position(None, Standard)
    val g = Game
      .make(
        position = pos,
        clock = Some(Clock.Config(600, 0, 0, 0).toClock(pos.color).copy(timestamper = time)),
        initialSfen = None,
        sentePlayer =
          Player.make(Sente, senteUser, 1500, provisional = false, isBot = false, hasTitle = false),
        gotePlayer =
          Player.make(Gote, goteUser, 1500, provisional = false, isBot = false, hasTitle = false),
        mode = shogi.Mode.Casual,
        proMode = false,
        source = Source.Friend,
        notationImport = None,
      )
      .sloppy
      .start
    moves20.foldLeft(g) { (g, m) =>
      time.advance(100)
      g.applyGame(g.prepareMove(Usi(m).get, LagMetrics.empty).toOption.get, blur = false).game
    }
  }
}
