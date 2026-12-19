package lila.storm

import scala.concurrent.duration._

import com.github.blemale.scaffeine.LoadingCache
import com.roundeights.hasher.Algo

import lila.common.ThreadLocalRandom
import lila.common.Uptime
import lila.common.config.Secret
import lila.memo.CacheApi
import lila.user.User

final class StormSign(secret: Secret, cacheApi: CacheApi) {

  private val store: LoadingCache[User.ID, String] =
    cacheApi.scaffeine
      .expireAfterAccess(24 hours)
      .build(_ => ThreadLocalRandom nextString 12)

  private val signer = Algo hmac secret.value

  def getPrev(user: User): String = store get user.id

  // after a restart the client keys are unknown, so unsigned runs are accepted for a while,
  // but only a valid signature becomes the next key
  def check(user: User, signed: String): Boolean = signed != "undefined" && {
    val prev = store.get(user.id)
    // compare-and-set, so that concurrent requests cannot both use the same key
    val valid = (signer.sha1(prev) hash_= signed) && store.asMap().replace(user.id, prev, signed)
    valid || !Uptime.startedSinceMinutes(5)
  }
}
