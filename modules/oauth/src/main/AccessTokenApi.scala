package lila.oauth

import java.time.Instant
import scala.concurrent.duration._

import reactivemongo.api.bson._

import lila.common.Bearer
import lila.common.LilaTime
import lila.db.dsl._
import lila.user.User

final class AccessTokenApi(
    coll: Coll,
    authorizationApi: AuthorizationApi,
    cacheApi: lila.memo.CacheApi,
)(implicit ec: scala.concurrent.ExecutionContext) {
  import AccessToken.{ BSONFields => F }
  import OAuthScope.scopeHandler

  private def create(token: AccessToken, plain: Bearer): Fu[AccessToken.WithPlain] =
    coll.insert.one(token).inject(AccessToken.WithPlain(token, plain))

  def create(setup: OAuthTokenForm.Data, me: User): Fu[AccessToken.WithPlain] = {
    val plain = Bearer.randomPersonal()
    create(
      AccessToken(
        id = AccessToken.Id.from(plain),
        userId = me.id,
        description = setup.description.some,
        createdAt = nowInstant.some,
        scopes = setup.scopes.flatMap(OAuthScope.grantableByKey.get),
        clientOrigin = None,
        expires = None,
      ),
      plain,
    )
  }

  def create(granted: AccessTokenRequest.Granted): Fu[AccessToken.WithPlain] = {
    val plain = Bearer.random()
    create(
      AccessToken(
        id = AccessToken.Id.from(plain),
        userId = granted.userId,
        description = None,
        createdAt = nowInstant.some,
        scopes = granted.storableScopes,
        clientOrigin = granted.redirectUri.clientOrigin.some,
        expires = LilaTime.plusMonths(nowInstant, 12).some,
      ),
      plain,
    )
  }

  def listPersonal(user: User): Fu[List[AccessToken]] =
    coll
      .find(
        $doc(
          F.userId       -> user.id,
          F.clientOrigin -> $exists(false),
        ),
      )
      .sort($sort desc F.createdAt)
      .cursor[AccessToken]()
      .list(100)

  def countPersonal(user: User): Fu[Int] =
    coll.countSel(
      $doc(
        F.userId       -> user.id,
        F.clientOrigin -> $exists(false),
      ),
    )

  def listClients(user: User, limit: Int): Fu[List[AccessTokenApi.Client]] =
    coll.aggregateList(limit) { framework =>
      import framework._
      Match(
        $doc(
          F.userId       -> user.id,
          F.clientOrigin -> $exists(true),
        ),
      ) -> List(
        Unwind(path = F.scopes, includeArrayIndex = None, preserveNullAndEmptyArrays = Some(true)),
        GroupField(F.clientOrigin)(
          F.usedAt -> MaxField(F.usedAt),
          F.scopes -> AddFieldToSet(F.scopes),
        ),
        Sort(Descending(F.usedAt)),
        Limit(limit),
      )
    } map { docs =>
      for {
        doc    <- docs
        origin <- doc.getAsOpt[String]("_id")
        usedAt = doc.getAsOpt[Instant](F.usedAt)
        scopes <- doc.getAsOpt[List[OAuthScope]](F.scopes)
      } yield AccessTokenApi.Client(origin, usedAt, scopes)
    }

  def revokeById(id: AccessToken.Id, user: User): Funit =
    coll.delete
      .one(
        $doc(
          F.id     -> id,
          F.userId -> user.id,
        ),
      )
      .map(_ => invalidateCached(id))

  // the pending codes go first, or one could still be exchanged for a new token
  def revokeByClientOrigin(clientOrigin: String, user: User): Funit =
    authorizationApi.deletePending(user.id) >>
      revokeAll(user.id, $doc(F.clientOrigin -> clientOrigin))

  def revokeMobile(userId: User.ID): Funit =
    authorizationApi.deletePending(userId) >>
      revokeAll(userId, $doc(F.scopes -> (OAuthScope.Web.Mobile: OAuthScope)))

  private def revokeAll(userId: User.ID, matching: Bdoc): Funit = {
    val selector = $doc(F.userId -> userId) ++ matching
    coll
      .find(selector, $doc(F.id -> 1).some)
      .sort($sort desc F.usedAt)
      .cursor[Bdoc]()
      .list()
      .flatMap { invalidate =>
        coll.delete
          .one(selector)
          .map(_ => invalidate.flatMap(_.getAsOpt[AccessToken.Id](F.id)).foreach(invalidateCached))
      }
  }

  def revoke(bearer: Bearer) = {
    val id = AccessToken.Id.from(bearer)
    coll.delete.one($id(id)).map(_ => invalidateCached(id))
  }

  def get(bearer: Bearer): Fu[Option[AccessToken.ForAuth]] =
    accessTokenCache.get(AccessToken.Id.from(bearer)).dmap(_.filterNot(_.isExpired))

  private val accessTokenCache =
    cacheApi[AccessToken.Id, Option[AccessToken.ForAuth]](64, "oauth.access_token") {
      _.expireAfterWrite(5 minutes)
        .buildAsyncFuture(fetchAccessToken)
    }

  private def fetchAccessToken(id: AccessToken.Id): Fu[Option[AccessToken.ForAuth]] =
    coll.findAndUpdateEasy[AccessToken.ForAuth](
      selector = $id(id),
      update = $set(F.usedAt -> nowInstant),
      fields = AccessToken.forAuthProjection.some,
    )

  private def invalidateCached(id: AccessToken.Id): Unit =
    accessTokenCache.put(id, fuccess(none))
}

object AccessTokenApi {
  case class Client(
      origin: String,
      usedAt: Option[Instant],
      scopes: List[OAuthScope],
  )
}
