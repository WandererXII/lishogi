package lila.memo

import scala.concurrent.duration.FiniteDuration

import com.github.benmanes.caffeine.cache.RemovalCause
import com.github.blemale.scaffeine.Cache

// calls a function when a key expires
final class ExpireCallbackMemo(
    ttl: FiniteDuration,
    callback: String => Unit,
    initialCapacity: Int = 1024,
) {

  private val cache: Cache[String, Boolean] = CacheApi.scaffeine
    .expireAfterWrite(ttl)
    .initialCapacity(initialCapacity)
    .removalListener[String, Boolean] { (key, _, cause) =>
      if (cause == RemovalCause.EXPIRED) callback(key)
    }
    .build[String, Boolean]()

  def get(key: String): Boolean = cache.getIfPresent(key).isDefined

  def put(key: String): Unit = cache.put(key, true)

  // does not call the expiration callback
  def remove(key: String): Unit = cache.invalidate(key)

  // approximate: may include expired keys not yet cleaned up
  def count: Int = cache.estimatedSize().toInt

  def keySet: Set[String] = cache.asMap().keySet.toSet
}
