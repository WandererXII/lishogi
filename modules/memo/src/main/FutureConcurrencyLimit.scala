package lila.memo

import scala.concurrent.duration.FiniteDuration

import play.api.mvc.Result

/** only allow one future at a time per key
  */
final class FutureConcurrencyLimit[K](
    key: String,
    ttl: FiniteDuration,
    maxConcurrency: Int = 1,
    toString: K => String = (k: K) => k.toString,
)(implicit ec: scala.concurrent.ExecutionContext) {

  private val storage = lila.memo.CacheApi.scaffeineNoScheduler
    .expireAfterWrite(ttl)
    .build[String, Int]()

  private val concurrentMap = storage.underlying.asMap

  private lazy val monitor = lila.mon.security.concurrencyLimit(key)

  def apply(k: K, limited: => Fu[Result])(op: => Fu[Result]): Fu[Result] =
    if (tryAcquire(k))
      op addEffectAnyway {
        dec(k)
      }
    else {
      monitor.increment()
      limited
    }

  private def get(k: K): Int = ~storage.getIfPresent(toString(k))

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

  private def dec(k: K): Unit =
    concurrentMap.computeIfPresent(toString(k), (_, c) => (c - 1) atLeast 0).unit
}
