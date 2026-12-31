package lila.pref

import com.softwaremill.macwire.Module

import lila.common.config.CollName

@Module
final class Env(
    cacheApi: lila.memo.CacheApi,
    mongoCache: lila.memo.MongoCache.Api,
    userRepo: lila.user.UserRepo,
    db: lila.db.Db,
)(implicit ec: scala.concurrent.ExecutionContext, system: akka.actor.ActorSystem) {

  private val coll = db(CollName("pref"))

  val api = new PrefApi(coll, cacheApi)

  lazy val stats = new PrefStatsApi(coll, userRepo, mongoCache)
}
