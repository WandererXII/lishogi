package lila.round

import scala.concurrent.ExecutionContextExecutor

import play.api.libs.json._

import akka.actor._
import akka.stream.scaladsl._

import lila.common.Bus
import lila.game.actorApi.MoveGameEvent
import lila.hub.actorApi.game.ChangeFeatured
import lila.socket.Socket.makeMessage

final private class TvBroadcast extends Actor {

  import TvBroadcast._

  private var queues = Set.empty[Queue]

  private var featuredId = none[String]

  // last `featured` message, sent to new subscribers so they know which game the moves belong to
  private var featuredMsg = none[JsObject]

  // last move of the featured game, so new subscribers don't stay on the board rendered at selection
  private var lastMoveMsg = none[JsObject]

  Bus.subscribe(self, "changeFeaturedGame")

  implicit def system: ExecutionContextExecutor = context.dispatcher

  override def postStop() = {
    super.postStop()
    unsubscribeFromFeaturedId()
  }

  def receive = {

    case TvBroadcast.Connect =>
      sender() ! Source
        .queue[JsValue](8, akka.stream.OverflowStrategy.dropHead)
        .mapMaterializedValue { queue =>
          self ! Add(queue)
          queue.watchCompletion().foreach { _ =>
            self ! Remove(queue)
          }
        }

    case Add(queue) =>
      queues = queues + queue
      featuredMsg foreach queue.offer
      lastMoveMsg foreach queue.offer
    case Remove(queue) => queues = queues - queue

    case ChangeFeatured(id, msg, _) =>
      unsubscribeFromFeaturedId()
      Bus.subscribe(self, MoveGameEvent makeChan id)
      featuredId = id.some
      featuredMsg = msg.some
      lastMoveMsg = none
      queues.foreach(_ offer msg)

    case MoveGameEvent(_, sfen, move) =>
      val msg = makeMessage(
        "sfen",
        Json.obj(
          "sfen" -> sfen,
          "lm"   -> move,
        ),
      )
      lastMoveMsg = msg.some
      queues.foreach(_ offer msg)
  }

  def unsubscribeFromFeaturedId() =
    featuredId foreach { previous =>
      Bus.unsubscribe(self, MoveGameEvent makeChan previous)
    }
}

object TvBroadcast {

  type SourceType = Source[JsValue, _]
  type Queue      = SourceQueueWithComplete[JsValue]

  case object Connect

  case class Add(q: Queue)
  case class Remove(q: Queue)
}
