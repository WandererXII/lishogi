package lila.memo

import scala.concurrent.duration.FiniteDuration

/** side effect throttler that allows X ops per Y unit of time
  */
final class RateLimit[K](
    credits: Int,
    duration: FiniteDuration,
    key: String,
    enforce: Boolean = true,
    log: Boolean = true,
) extends RateLimit.RateLimiter[K] {
  import RateLimit._

  private val storage = lila.memo.CacheApi.scaffeineNoScheduler
    .expireAfterWrite(duration)
    .build[K, (Cost, ClearAt)]()

  private def makeClearAt = nowMillis + duration.toMillis

  private lazy val logger  = lila.log("ratelimit").branch(key)
  private lazy val monitor = lila.mon.security.rateLimit(key)

  def chargeable[A](k: K, cost: Cost = 1, msg: => String = "")(
      op: Charge => A,
  )(default: => A): A =
    apply(k, cost, msg) { op(c => apply(k, c, s"charge: $msg") {} {}) }(default)

  def apply[A](k: K, cost: Cost = 1, msg: => String = "")(op: => A)(default: => A): A =
    if (cost < 1) op
    else {
      // decide and charge in one atomic step; op/default run after the compute
      var accepted = true
      storage.underlying.asMap.compute(
        k,
        (_, prev) =>
          Option(prev) match {
            case None                                      => cost       -> makeClearAt
            case Some((a, clearAt)) if a < credits         => (a + cost) -> clearAt
            case Some((_, clearAt)) if nowMillis > clearAt => cost       -> makeClearAt
            case _ =>
              accepted = false
              prev
          },
      )
      if (accepted) op
      else if (enforce) {
        if (log) logger.info(s"$credits/$duration $k cost: $cost $msg")
        monitor.increment()
        default
      } else op
    }
}

object RateLimit {

  type Charge = Cost => Unit
  type Cost   = Int

  trait RateLimiter[K] {

    def apply[A](k: K, cost: Cost = 1, msg: => String = "")(op: => A)(default: => A): A

    def chargeable[A](k: K, cost: Cost = 1, msg: => String = "")(op: Charge => A)(default: => A): A
  }

  def composite[K](
      key: String,
      enforce: Boolean = true,
      log: Boolean = true,
  )(rules: (String, Int, FiniteDuration)*): RateLimiter[K] = {

    val limiters: Seq[RateLimit[K]] = rules.map { case (subKey, credits, duration) =>
      new RateLimit[K](
        credits = credits,
        duration = duration,
        key = s"$key.$subKey",
        enforce = enforce,
        log = log,
      )
    }

    new RateLimiter[K] {

      def apply[A](k: K, cost: Cost = 1, msg: => String = "")(op: => A)(default: => A): A = {
        val accepted = limiters.foldLeft(true) {
          case (true, limiter) => limiter(k, cost, msg)(true)(false)
          case (false, _)      => false
        }
        if (accepted) op else default
      }

      def chargeable[A](k: K, cost: Cost = 1, msg: => String = "")(
          op: Charge => A,
      )(default: => A): A = {
        apply(k, cost, msg) { op(c => apply(k, c, s"charge: $msg") {} {}) }(default)
      }
    }
  }

  private type ClearAt = Long
}
