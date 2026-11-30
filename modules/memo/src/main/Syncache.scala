package lila.memo

import scala.concurrent.Await
import scala.concurrent.duration._
import scala.jdk.FutureConverters._
import scala.util.Success
import scala.util.chaining._

import com.github.blemale.scaffeine.AsyncLoadingCache

import lila.common.Uptime

/** A synchronous cache from asynchronous computations. It will attempt to serve cached responses
  * synchronously. If none is available, it starts an async computation, and either waits for the
  * result or serves a default value.
  */
final private[memo] class Syncache[K, V](
    name: String,
    initialCapacity: Int,
    compute: K => Fu[V],
    default: K => V,
    strategy: Syncache.Strategy,
    lifetime: Syncache.Lifetime,
)(implicit ec: scala.concurrent.ExecutionContext) {

  import Syncache._

  private[memo] val cache: AsyncLoadingCache[K, V] =
    CacheApi.scaffeine
      .initialCapacity(initialCapacity)
      .recordStats()
      .pipe { c =>
        lifetime match {
          case ExpireAfterAccess(duration) => c.expireAfterAccess(duration)
          case ExpireAfterWrite(duration)  => c.expireAfterWrite(duration)
          case RefreshAfterWrite(duration) => c.refreshAfterWrite(duration)
          case NoExpire                    => c
        }
      }
      .buildAsyncFuture[K, V](
        loader = k =>
          compute(k)
            .mon(_ => recCompute)
            .addFailureEffect { e =>
              logger.branch(s"syncache $name").warn(s"key=$k", e)
            },
        reloadLoader = Some((k: K, _: V) => compute(k).mon(_ => recCompute)),
      )

  // get the value asynchronously, never blocks (preferred)
  def async(k: K): Fu[V] =
    cache.get(k).recover { case _: Exception => default(k) }

  // get the value synchronously, might block depending on strategy
  def sync(k: K): V = {
    val future = cache.underlying.get(k)
    if (future.isDone) {
      if (future.isCompletedExceptionally) default(k)
      else future.join()
    } else {
      incMiss()
      strategy match {
        case NeverWait            => default(k)
        case AlwaysWait(duration) => waitForResult(k, future.asScala, duration)
        case WaitAfterUptime(duration, uptime) =>
          if (Uptime startedSinceSeconds uptime) waitForResult(k, future.asScala, duration)
          else default(k)
      }
    }
  }

  def asyncMany(ks: List[K]): Fu[List[V]] = ks.map(async).sequenceFu

  def invalidate(k: K): Unit = cache.synchronous().invalidate(k)

  def preloadOne(k: K): Funit = async(k).void

  def preloadMany(ks: Seq[K]): Funit = ks.distinct.map(preloadOne).sequenceFu.void
  def preloadSet(ks: Set[K]): Funit  = ks.map(preloadOne).sequenceFu.void

  def set(k: K, v: V): Unit = cache.put(k, fuccess(v))

  private def waitForResult(k: K, fu: Fu[V], duration: FiniteDuration): V =
    try {
      lila.common.Chronometer
        .syncMon(_ => recWait) {
          Await.ready(fu, duration)
        }
        .value match {
        case Some(Success(v)) => v
        case _                => default(k)
      }
    } catch {
      case _: java.util.concurrent.TimeoutException =>
        incTimeout()
        default(k)
      case _: InterruptedException =>
        default(k)
    }

  private val incMiss    = lila.mon.syncache.miss(name).increment _
  private val incTimeout = lila.mon.syncache.timeout(name).increment _
  private val recWait    = lila.mon.syncache.wait(name)
  private val recCompute = lila.mon.syncache.compute(name)
}

object Syncache {

  sealed trait Strategy
  case object NeverWait                                                         extends Strategy
  case class AlwaysWait(duration: FiniteDuration)                               extends Strategy
  case class WaitAfterUptime(duration: FiniteDuration, uptimeSeconds: Int = 20) extends Strategy

  sealed trait Lifetime
  case class ExpireAfterAccess(duration: FiniteDuration) extends Lifetime
  case class ExpireAfterWrite(duration: FiniteDuration)  extends Lifetime
  case class RefreshAfterWrite(duration: FiniteDuration) extends Lifetime
  case object NoExpire                                   extends Lifetime
}
