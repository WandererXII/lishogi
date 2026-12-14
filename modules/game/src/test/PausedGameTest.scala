package lila.game

import org.specs2.mutable.Specification

import shogi.Gote
import shogi.Sente
import shogi.format.usi.Usi
import shogi.variant.Standard

import lila.game.clock.LagMetrics

class PausedGameTest extends Specification {

  import BSONHandlers.gameBSONHandler

  private def make: Game =
    Game
      .make(
        position = shogi.Position(None, Standard),
        initialSfen = None,
        sentePlayer = Player.make(Sente),
        gotePlayer = Player.make(Gote),
        mode = shogi.Mode.Casual,
        proMode = false,
        source = Source.Friend,
        notationImport = None,
        clock = Some(lila.game.clock.Clock.Config(300, 0, 0, 0).toClock(Sente)),
      )
      .sloppy
      .start

  private def play(game: Game, moves: String*): Game =
    moves.foldLeft(game) { (g, m) =>
      g.applyGame(g.prepareMove(Usi(m).get, LagMetrics.empty).toOption.get, blur = false).game
    }

  private def roundTrip(game: Game): Game = gameBSONHandler.read(gameBSONHandler.write(game))

  // sente seals 2g2f after 7g7f 3c3d
  private val sealedUsi = Usi("2g2f").get
  private def sealedGame: Game = {
    val game     = play(make, "7g7f", "3c3d")
    val prepared = game.prepareMove(sealedUsi, LagMetrics.empty).toOption.get
    game.pauseAndSealUsi(sealedUsi, prepared, blur = false).game
  }

  "force paused game" should {
    "keep the clock color of the side to move after reload" in {
      val game = play(make, "7g7f", "3c3d", "2g2f")
      game.turnColor must_== Gote
      game.clock.map(_.color) must beSome(Gote: shogi.Color)
      val paused = game.forcePause
      paused.paused must beTrue
      paused.sealedUsi must beNone
      val read = roundTrip(paused)
      read.paused must beTrue
      read.clock.map(_.color) must beSome(Gote: shogi.Color)
      read.clock.exists(_.isRunning) must beFalse
      val resumed = read.resume
      resumed.clock.map(_.color) must beSome(Gote: shogi.Color)
      resumed.clock.exists(_.isRunning) must beTrue
    }
  }

  "sealed move pause" should {
    "switch the clock color, also after reload" in {
      val paused = sealedGame
      paused.clock.map(_.color) must beSome(Gote: shogi.Color)
      val read = roundTrip(paused)
      read.sealedUsi must beSome(sealedUsi)
      read.clock.map(_.color) must beSome(Gote: shogi.Color)
    }
    "add the sealer's clock history entry" in {
      val g2 = play(make, "7g7f", "3c3d")
      sealedGame.clockHistory.map(_(Sente).size) must_== g2.clockHistory.map(_(Sente).size + 1)
    }
    "leave the game neither drawable nor finished" in {
      val paused = sealedGame
      paused.drawable must beFalse
      paused.paused must beTrue
    }
  }

  "finishing a paused game" should {
    "drop the sealed move" in {
      val paused = sealedGame
      paused.sealedUsi must beSome
      val finished = paused.finish(shogi.Status.Resign, Some(Gote))
      finished.finished must beTrue
      finished.sealedUsi must beNone
    }
    "record one final entry for the sealer, like a mid-turn resign" in {
      val g2             = play(make, "7g7f", "3c3d")
      val finishedSealed = sealedGame.finish(shogi.Status.Resign, Some(Gote))
      val finishedNormal = g2.finish(shogi.Status.Resign, Some(Gote))
      finishedSealed.clockHistory.map(_(Sente).size) must_==
        finishedNormal.clockHistory.map(_(Sente).size)
      finishedSealed.clockHistory.map(_(Gote).size) must_==
        finishedNormal.clockHistory.map(_(Gote).size)
    }
    "still record a final entry for a force-paused game" in {
      val g1 = play(make, "7g7f")
      g1.forcePause.finish(shogi.Status.Resign, Some(Sente)).clockHistory.map(_.size) must_==
        g1.finish(shogi.Status.Resign, Some(Sente)).clockHistory.map(_.size)
    }
  }
}
