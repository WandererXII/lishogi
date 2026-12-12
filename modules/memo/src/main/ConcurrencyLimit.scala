package lila.memo

import scala.concurrent.duration.FiniteDuration
import scala.util.Try

import play.api.libs.json.Json
import play.api.mvc.Result
import play.api.mvc.Results.TooManyRequests

import akka.stream.scaladsl._

/** only allow one stream at a time per key
  */
final class ConcurrencyLimit[K](
    name: String,
    key: String,
    ttl: FiniteDuration,
    maxConcurrency: Int = 1,
    limitedDefault: Int => Result = ConcurrencyLimit.limitedDefault _,
    toString: K => String = (k: K) => k.toString,
)(implicit ec: scala.concurrent.ExecutionContext) {

  private val storage = lila.memo.CacheApi.scaffeineNoScheduler
    .expireAfterWrite(ttl)
    .build[String, Int]()

  private val concurrentMap = storage.underlying.asMap

  private lazy val logger  = lila.log("concurrencylimit").branch(name)
  private lazy val monitor = lila.mon.security.concurrencyLimit(key)

  // takes a slot, then gives it back when the stream terminates.
  // makeSource may refuse (none) or throw, then no stream runs and the slot is given back at once.
  def compose[T](k: K, msg: => String = "")(
      makeSource: => Option[Source[T, _]],
  ): Option[Source[T, _]] =
    if (tryAcquire(k)) {
      val source = Try(makeSource)
      if (!source.toOption.exists(_.isDefined)) release(k)
      source.get map {
        _.watchTermination() { (_, done) =>
          done.onComplete { _ =>
            release(k)
          }
        }
      }
    } else {
      logger.info(s"$k $msg")
      monitor.increment()
      none
    }

  def apply[T](k: K, msg: => String = "")(
      makeSource: => Source[T, _],
  )(makeResult: Source[T, _] => Result): Result =
    compose[T](k, msg)(some(makeSource)).fold(limitedDefault(maxConcurrency))(makeResult)

  private def release(k: K): Unit =
    concurrentMap.computeIfPresent(toString(k), (_, c) => (c - 1) atLeast 0).unit

  private def get(k: K) = ~storage.getIfPresent(toString(k))

  // check and take a slot in one atomic step.
  // The get first keeps refused requests from resetting the ttl
  private def tryAcquire(k: K): Boolean = get(k) < maxConcurrency && {
    var acquired = false
    concurrentMap.compute(
      toString(k),
      (_, c) => {
        val current = ~Option(c)
        acquired = current < maxConcurrency
        if (acquired) current + 1 else c
      },
    )
    acquired
  }
}

object ConcurrencyLimit {

  def limitedDefault(max: Int) =
    TooManyRequests(Json.obj("error" -> s"Please only run $max request(s) at a time"))
}
