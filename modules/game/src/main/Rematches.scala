package lila.game

import scala.concurrent.ExecutionContext
import scala.concurrent.duration._

import shogi.Color

/* Prev game ID -> Next game ID
 * The next game might not yet exist in the DB,
 * in which case the next game ID will set when
 * the game is created.
 * That mechanism is used by bots/boards who receive
 * rematch offers as challenges.
 */
final class Rematches(idGenerator: IdGenerator)(implicit ec: ExecutionContext) {

  import Rematches._

  // games without a clock (corres, unlimited) are often answered much later:
  // keep their entries as long as a rematch challenge can be pending (`Challenge.make`: 2 weeks)
  private def keepFor(game: Game) = if (game.hasClock) 1 hour else 14 days

  private case class Entry[A](value: A, keep: FiniteDuration)

  private def entryCache[A] = lila.memo.CacheApi.scaffeineNoScheduler
    .expireAfter[Game.ID, Entry[A]](
      create = (_, e) => e.keep,
      update = (_, e, _) => e.keep,
      read = (_, _, left) => left,
    )
    .build[Game.ID, Entry[A]]()

  private val cache = entryCache[NextGame]

  // challengeId -> prevGameId
  private val offeredReverseLookup = entryCache[Game.ID]

  def prevGameIdOffering(id: Game.ID) = offeredReverseLookup.getIfPresent(id).map(_.value)

  def get(prev: Game.ID)           = cache.getIfPresent(prev).map(_.value)
  def getOffered(prev: Game.ID)    = get(prev) collect { case o: Offered => o }
  def getAccepted(prev: Game.ID)   = get(prev) collect { case a: Accepted => a }
  def getAcceptedId(prev: Game.ID) = getAccepted(prev).map(_.nextId)

  def isOffering(pov: PovRef) = getOffered(pov.gameId).exists(_.by == pov.color)

  def offer(pov: Pov): Fu[Game.ID] = offer(pov.ref, keepFor(pov.game))

  def offer(pov: PovRef, keep: FiniteDuration = 1 hour): Fu[Game.ID] =
    (getOffered(pov.gameId) match {
      case Some(existing) => fuccess(existing.copy(by = pov.color))
      case None           => idGenerator.game map { Offered(pov.color, _) }
    }) map { offer =>
      cache.put(pov.gameId, Entry(offer, keep))
      offeredReverseLookup.put(offer.nextId, Entry(pov.gameId, keep))
      offer.nextId
    }

  def drop(prev: Game.ID) = {
    get(prev) collect { case Offered(_, nextId) => nextId } foreach offeredReverseLookup.invalidate
    cache.invalidate(prev)
  }

  def accept(prev: Game.ID, next: Game): Unit = accept(prev, next.id, keepFor(next))

  def accept(prev: Game.ID, next: Game.ID, keep: FiniteDuration = 1 hour): Unit = {
    cache.put(prev, Entry(Accepted(next), keep))
    offeredReverseLookup.invalidate(next)
  }
}

object Rematches {

  sealed trait NextGame { val nextId: Game.ID }
  case class Offered(by: Color, nextId: Game.ID) extends NextGame // game doesn't yet exist
  case class Accepted(nextId: Game.ID)           extends NextGame // game exists
}
