package lila.evalCache

import scala.concurrent.duration._

import play.api.libs.json.JsObject

import org.joda.time.DateTime

import shogi.format.forsyth.Sfen
import shogi.variant.Variant

import lila.db.dsl._
import lila.memo.CacheApi._
import lila.socket.Socket

final class EvalCacheApi(
    coll: Coll,
    truster: EvalCacheTruster,
    upgrade: EvalCacheUpgrade,
    cacheApi: lila.memo.CacheApi,
)(implicit ec: scala.concurrent.ExecutionContext, system: akka.actor.ActorSystem) {

  import BSONHandlers._
  import EvalCacheEntry._

  def getEvalJson(variant: Variant, sfen: Sfen, multiPv: Int): Fu[Option[JsObject]] =
    getEval(
      id = Id(variant, SmallSfen.make(sfen)),
      multiPv = multiPv,
    ) map {
      _.map { JsonHandlers.writeEval(_, sfen) }
    }

  def put(trustedUser: TrustedUser, candidate: Input.Candidate, sri: Socket.Sri): Funit =
    candidate.input ?? { put(trustedUser, _, sri) }

  def shouldPut = truster shouldPut _

  def getSinglePvEval(variant: Variant, sfen: Sfen): Fu[Option[Eval]] =
    getEval(
      id = Id(variant, SmallSfen.make(sfen)),
      multiPv = 1,
    )

  private[evalCache] def drop(variant: Variant, sfen: Sfen): Funit = {
    val id = Id(variant, SmallSfen.make(sfen))
    coll.delete.one($id(id)).void >>- cache.invalidate(id)
  }

  private val cache = cacheApi[Id, Option[EvalCacheEntry]](1024, "evalCache") {
    _.expireAfterAccess(5 minutes)
      .buildAsyncFuture(fetchAndSetAccess)
  }

  private def getEval(id: Id, multiPv: Int): Fu[Option[Eval]] =
    getEntry(id) map {
      _.flatMap(_ makeBestMultiPvEval multiPv)
    }

  private def getEntry(id: Id): Fu[Option[EvalCacheEntry]] = cache get id

  private def fetchAndSetAccess(id: Id): Fu[Option[EvalCacheEntry]] =
    coll.one[EvalCacheEntry]($id(id)) addEffect { res =>
      if (res.isDefined) coll.updateFieldUnchecked($id(id), "usedAt", DateTime.now)
    }

  private def put(trustedUser: TrustedUser, input: Input, sri: Socket.Sri): Funit =
    Validator(input) match {
      case Some(error) =>
        logger.info(s"Invalid from ${trustedUser.user.username} $error ${input.sfen}")
        funit
      case None =>
        // one put at a time per position, so concurrent puts don't overwrite each other
        putSequencer(s"${input.id.variant.id}:${input.id.smallSfen.value}") {
          getEntry(input.id) flatMap {
            case None =>
              val entry = EvalCacheEntry(
                _id = input.id,
                nbMoves = destSize(input.id.variant, input.sfen),
                evals = List(input.eval),
                usedAt = DateTime.now,
              )
              coll.insert
                .one(entry)
                .void
                .>>- {
                  cache.put(input.id, fuccess(entry.some))
                  upgrade.onEval(input, sri)
                }
                .recover(lila.db.ignoreDuplicateKey)
            case Some(oldEntry) =>
              val entry = oldEntry add input.eval
              !(entry similarTo oldEntry) ?? {
                coll.update.one($id(entry.id), entry, upsert = true).void >>- {
                  cache.put(input.id, fuccess(entry.some))
                  upgrade.onEval(input, sri)
                }
              }
          }
        }
    }

  private val putSequencer = new lila.hub.DuctSequencers(
    maxSize = 64,
    expiration = 1 minute,
    timeout = 5 seconds,
    name = "evalCache.put",
  )

  private def destSize(variant: shogi.variant.Variant, sfen: Sfen): Int =
    ~(sfen.toPosition(variant) map { position =>
      position.moveActors.values.map(_.toUsis.size).sum +
        position.dropActors.values.map(_.destinations.size).sum
    })
}
