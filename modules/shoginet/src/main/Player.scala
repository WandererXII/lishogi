package lila.shoginet

import scala.concurrent.duration._

import org.joda.time.DateTime

import shogi.Gote
import shogi.Sente

import lila.common.Bus
import lila.common.Random.approximately
import lila.game.Game
import lila.game.clock.Clock
import lila.hub.actorApi.map.Tell
import lila.hub.actorApi.round.ShoginetPlay
import lila.hub.actorApi.round.ShoginetResign

final class Player(
    moveDb: MoveDB,
    val maxPlies: Int,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    system: akka.actor.ActorSystem,
) {

  def apply(game: Game): Funit =
    game.aiEngine ?? { engine =>
      val openingBookUsi =
        (engine.level <= maxLevelForOpeningBook && OpeningBook.valid(game)) ?? OpeningBook.find(
          game,
        )
      openingBookUsi.fold {
        makeWork(game, engine).addEffect(moveDb.add).void
      } { usi =>
        lila.common.Future.delay(if (game.onePlayerHasMoved) 500.millis else 1000.millis) {
          fuccess {
            Bus.publish(Tell(game.id, ShoginetPlay(usi, game.position.toSfen)), "roundSocket")
          }
        }
      }
    } recover { case e: Exception =>
      logger.info(e.getMessage)
      Bus.publish(Tell(game.id, ShoginetResign(game.position.toSfen)), "roundSocket")
    }

  private val maxLevelForOpeningBook = 8

  private val delayFactor  = 0.011f
  private val defaultClock = Clock(300, 0, 0, 0, Sente)

  private def delayFor(g: Game): Option[FiniteDuration] =
    if (!g.bothPlayersHaveMoved) 2.seconds.some
    else
      for {
        pov <- g.aiPov
        clock     = g.clock | defaultClock
        totalTime = clock.estimateTotalTime.centis
        if totalTime > 20 * 100
        delay = (clock.currentClockFor(pov.color).time.centis atMost totalTime) * delayFactor
        accel = 1 - ((g.plies - 20) atLeast 0 atMost 100) / 150f
        sleep = (delay * accel) atMost 500
        if sleep > 25
        millis     = sleep * 10
        randomized = approximately(0.5f)(millis)
        divider    = (if (g.hasBot) 1 else if (g.plies > 10) 2 else 4)
        divided    = randomized / divider
      } yield divided.millis

  private def makeWork(game: Game, ec: lila.game.EngineConfig): Fu[Work.Move] =
    if (game.position.playable(strict = true))
      if (game.playedPlies <= maxPlies)
        fuccess(
          Work.Move(
            _id = Work.makeId,
            ply = game.plies,
            game = Work.Game(
              id = game.id,
              initialSfen = game.initialSfen,
              studyId = none,
              variant = game.variant,
              moves = game.usis.map(_.usi) mkString " ",
            ),
            currentSfen = game.position.toSfen,
            level = ec.level,
            engine = ec.engine.name,
            clock = game.clock.map { clk =>
              Work.Clock(
                btime = clk.currentClockFor(Sente).time.centis,
                wtime = clk.currentClockFor(Gote).time.centis,
                inc = clk.incrementSeconds,
                byo = clk.byoyomiSeconds,
              )
            },
            tries = 0,
            lastTryByKey = none,
            acquired = none,
            delayMillis = delayFor(game).map(_.toMillis.toInt),
            createdAt = DateTime.now,
          ),
        )
      else fufail(s"[shoginet] Too many moves (${game.playedPlies}), won't play ${game.id}")
    else fufail(s"[shoginet] invalid position on ${game.id}")
}
