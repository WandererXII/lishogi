package lila.bot

import scala.concurrent.duration._

import play.api.i18n.Lang
import play.api.libs.json._

import akka.actor._
import akka.stream.scaladsl._

import lila.chat.AnonLine
import lila.chat.Chat
import lila.chat.UserLine
import lila.common.Bus
import lila.game.Game
import lila.game.Pov
import lila.game.actorApi.AbortedBy
import lila.game.actorApi.FinishGame
import lila.game.actorApi.MoveGameEvent
import lila.game.actorApi.PauseGame
import lila.game.actorApi.ResumeGame
import lila.hub.actorApi.map.Tell
import lila.round.actorApi.BotConnected
import lila.round.actorApi.BotStillConnected
import lila.round.actorApi.RoundWsBoot
import lila.round.actorApi.round.QuietFlag

final class GameStateStream(
    onlineApiUsers: OnlineApiUsers,
    jsonView: BotJsonView,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    system: ActorSystem,
) {

  private case object SetOnline
  private case class User(id: lila.user.User.ID, isBot: Boolean)

  private val blueprint =
    Source.queue[Option[JsObject]](32, akka.stream.OverflowStrategy.dropHead)

  def apply(game: Game, as: shogi.Color, u: lila.user.User)(implicit
      lang: Lang,
  ): Source[Option[JsObject], _] = {

    // kill previous one if any
    Bus.publish(PoisonPill, uniqChan(game pov as))

    blueprint mapMaterializedValue { queue =>
      val actor = system.actorOf(
        Props(mkActor(game, as, User(u.id, u.isBot), queue)),
        name = s"GameStateStream:${game.id}:${lila.common.ThreadLocalRandom nextString 8}",
      )
      queue.watchCompletion().foreach { _ =>
        actor ! PoisonPill
      }
    }
  }

  private def uniqChan(pov: Pov) = s"gameStreamFor:${pov.fullId}"

  private def mkActor(
      game: Game,
      as: shogi.Color,
      user: User,
      queue: SourceQueueWithComplete[Option[JsObject]],
  )(implicit lang: Lang): Actor =
    new Actor {

      val id = game.id

      var gameOver = false

      // tells this stream apart from other streams of the same pov
      val streamId = lila.common.ThreadLocalRandom nextString 8

      private val classifiers = List(
        MoveGameEvent makeChan id,
        s"boardDrawOffer:${id}",
        s"boardTakeback:$id",
        "finishGame",
        "abortGame",
        "pauseGame",
        "resumeGame",
        uniqChan(game pov as),
        Chat chanOf Chat.Id(id),
        RoundWsBoot.chan,
      )

      override def preStart(): Unit = {
        super.preStart()
        Bus.subscribe(self, classifiers)
        // prepend the full game JSON at the start of the stream
        queue offer (jsonView gameFull game).some
        // close stream if game is over
        if (game.finishedOrAborted) onGameOver(none)
        else self ! SetOnline
        lila.mon.bot.gameStream("start").increment()
        Bus.publish(Tell(game.id, BotConnected(as, connected = true, streamId)), "roundSocket")
      }

      override def postStop(): Unit = {
        super.postStop()
        Bus.unsubscribe(self, classifiers)
        // hang around if game is over
        // so the opponent has a chance to rematch
        context.system.scheduler.scheduleOnce(if (gameOver) 10 second else 1 second) {
          Bus.publish(Tell(game.id, BotConnected(as, connected = false, streamId)), "roundSocket")
        }
        queue.complete()
        lila.mon.bot.gameStream("stop").increment().unit
      }

      def receive = {
        case MoveGameEvent(g, _, _) if g.id == id => pushState(g).unit
        // one shared game chat: lines by anyone but the players (or the system) are spectators'
        case lila.chat.actorApi.ChatLine(_, line @ UserLine(username, _, text, false, false)) =>
          pushChatLine(
            username,
            if (line.isSystem) lila.chat.SystemLineText(text) else text,
            player = line.isSystem || game.userIds.contains(line.userId),
          ).unit
        case lila.chat.actorApi.ChatLine(_, AnonLine(_, text)) =>
          pushChatLine(lila.user.User.anonymous, text, player = true).unit
        case FinishGame(g, _, _) if g.id == id                  => onGameOver(g.some).unit
        case AbortedBy(pov) if pov.gameId == id                 => onGameOver(pov.game.some).unit
        case lila.game.actorApi.BoardDrawOffer(g) if g.id == id => pushState(g).unit
        case lila.game.actorApi.BoardTakeback(g) if g.id == id  => pushState(g).unit
        // a paused game keeps the position before the sealed move, so it isn't shown
        case PauseGame(g) if g.id == id  => pushState(g).unit
        case ResumeGame(g) if g.id == id => pushState(g).unit
        // lila-ws restarted without the stream counts: count this stream again
        case RoundWsBoot =>
          Bus.publish(Tell(id, BotConnected(as, connected = true, streamId)), "roundSocket")
        case SetOnline =>
          onlineApiUsers.setOnline(user.id)
          // sent from the actor, so it can't come after the stream's BotConnected false
          Bus.publish(Tell(id, BotStillConnected(as, streamId)), "roundSocket")
          context.system.scheduler
            .scheduleOnce(6 second) {
              // gotta send a message to check if the client has disconnected
              queue offer None
              self ! SetOnline
              Bus.publish(Tell(id, QuietFlag), "roundSocket")
            }
            .unit
      }

      def pushState(g: Game): Funit =
        queue offer jsonView.gameState(g).some void

      def pushChatLine(username: String, text: String, player: Boolean): Funit =
        queue offer jsonView.chatLine(username, text, player).some void

      def onGameOver(g: Option[Game]) =
        g ?? pushState >>- {
          gameOver = true
          self ! PoisonPill
        }
    }
}
