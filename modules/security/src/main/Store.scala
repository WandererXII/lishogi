package lila.security

import java.time.Instant
import scala.concurrent.blocking
import scala.concurrent.duration._

import play.api.mvc.RequestHeader

import reactivemongo.api.CursorProducer
import reactivemongo.api.ReadPreference
import reactivemongo.api.bson.BSONDocumentHandler
import reactivemongo.api.bson.BSONDocumentReader
import reactivemongo.api.bson.BSONHandler
import reactivemongo.api.bson.Macros

import lila.common.HTTPRequest
import lila.common.IpAddress
import lila.common.LilaTime
import lila.common.ThreadLocalRandom
import lila.db.dsl._
import lila.user.User

final class Store(val coll: Coll, cacheApi: lila.memo.CacheApi, localIp: IpAddress)(implicit
    ec: scala.concurrent.ExecutionContext,
) {

  import Store._

  private val authCache = cacheApi[String, Option[AuthInfo]](2048, "security.authCache") {
    _.expireAfterAccess(5 minutes)
      .buildAsyncFuture[String, Option[AuthInfo]] { id =>
        coll
          .one[Bdoc]($doc("_id" -> id, "up" -> true), authInfoProjection)
          .map {
            _.flatMap { doc =>
              if (doc.getAsOpt[Instant]("date").fold(true)(_ isBefore nowInstant.minusHours(12)))
                coll.updateFieldUnchecked($id(id), "date", nowInstant)
              doc.getAsOpt[User.ID]("user") map { AuthInfo(_, doc.contains("fp")) }
            }
          }
      }
  }

  def authInfo(sessionId: String) = authCache get sessionId

  private val authInfoProjection =
    $doc("user" -> true, "fp" -> true, "date" -> true, "_id" -> false).some
  private def uncache(sessionId: String) =
    blocking { blockingUncache(sessionId) }
  private def uncacheAllOf(userId: User.ID): Funit =
    coll.distinctEasy[String, Seq]("_id", $doc("user" -> userId)) map { ids =>
      blocking {
        ids foreach blockingUncache
      }
    }
  // blocks loading values! https://github.com/ben-manes/caffeine/issues/148
  private def blockingUncache(sessionId: String) =
    authCache.underlying.synchronous.invalidate(sessionId)

  def save(
      sessionId: String,
      userId: User.ID,
      req: RequestHeader,
      up: Boolean,
      fp: Option[FingerPrint],
  ): Funit =
    coll.insert
      .one(
        $doc(
          "_id"  -> sessionId,
          "user" -> userId,
          "ip" -> (HTTPRequest.lastRemoteAddress(req) match {
            // randomize stresser IPs to relieve mod tools
            case ip if ip == localIp =>
              IpAddress(s"127.0.${ThreadLocalRandom nextInt 256}.${ThreadLocalRandom nextInt 256}")
            case ip => ip

          }),
          "ua"   -> HTTPRequest.userAgent(req).|("?"),
          "date" -> nowInstant,
          "up"   -> up,
          "fp"   -> fp.flatMap(FingerHash.apply).flatMap(fingerHashBSONHandler.writeOpt),
        ),
      )
      .void

  def delete(sessionId: String): Funit =
    coll.update
      .one(
        $id(sessionId),
        $set("up" -> false),
      )
      .void >>- uncache(sessionId)

  def closeUserAndSessionId(userId: User.ID, sessionId: String): Funit =
    coll.update
      .one(
        $doc("user" -> userId, "_id" -> sessionId, "up" -> true),
        $set("up"   -> false),
      )
      .void >>- uncache(sessionId)

  def closeUserExceptSessionId(userId: User.ID, sessionId: String): Funit =
    coll.update
      .one(
        $doc("user" -> userId, "_id" -> $ne(sessionId), "up" -> true),
        $set("up"   -> false),
        multi = true,
      )
      .void >> uncacheAllOf(userId)

  def closeAllSessionsOf(userId: User.ID): Funit =
    coll.update
      .one(
        $doc("user" -> userId, "up" -> true),
        $set("up"   -> false),
        multi = true,
      )
      .void >> uncacheAllOf(userId)

  implicit private val UserSessionBSONHandler: BSONDocumentHandler[UserSession] =
    Macros.handler[UserSession]
  def openSessions(userId: User.ID, nb: Int): Fu[List[UserSession]] =
    coll
      .find(
        $doc("user" -> userId, "up" -> true),
      )
      .sort($doc("date" -> -1))
      .cursor[UserSession]()
      .gather[List](nb)

  def setFingerPrint(id: String, fp: FingerPrint): Fu[Option[FingerHash]] =
    FingerHash(fp) match {
      case None => fuccess(none)
      case Some(hash) =>
        coll.updateField($id(id), "fp", hash) >>- {
          authInfo(id) foreach {
            _ foreach { i =>
              authCache.put(id, fuccess(i.copy(hasFp = true).some))
            }
          }
        } inject hash.some
    }

  def chronoInfoByUser(user: User): Fu[List[Info]] =
    coll
      .find(
        $doc(
          "user" -> user.id,
          "date" $gt (user.createdAt atLeast LilaTime.minusYears(nowInstant, 1)),
        ),
        $doc("_id" -> false, "ip" -> true, "ua" -> true, "fp" -> true, "date" -> true).some,
      )
      .sort($sort desc "date")
      .cursor[Info]()(InfoReader, implicitly[CursorProducer[Info]])
      .list(1000)

  // remains of never-confirmed accounts that got cleaned up
  private[security] def deletePreviousSessions(user: User) =
    coll.delete.one($doc("user" -> user.id, "date" $lt user.createdAt)).void

  implicit private val DedupInfoReader: BSONDocumentReader[DedupInfo] = Macros.reader[DedupInfo]

  def dedup(userId: User.ID, keepSessionId: String): Funit =
    coll
      .find(
        $doc(
          "user" -> userId,
          "up"   -> true,
        ),
      )
      .sort($doc("date" -> -1))
      .cursor[DedupInfo]()
      .list()
      .flatMap { sessions =>
        val olds = dedupIds(sessions, keepSessionId)
        coll.delete.one($inIds(olds)).void >>- blocking { olds foreach blockingUncache }
      }

  implicit private val IpAndFpReader: BSONDocumentReader[IpAndFp] = Macros.reader[IpAndFp]

  def ipsAndFps(userId: User.ID, max: Int = 50): Fu[List[IpAndFp]] =
    coll
      .find(
        $doc("user" -> userId),
        $doc("ip" -> true, "fp" -> true, "user" -> true, "_id" -> false).some,
      )
      .sort($sort desc "date")
      .cursor[IpAndFp](ReadPreference.secondaryPreferred)
      .list(max)

  def ips(user: User): Fu[Set[IpAddress]] =
    coll.distinctEasy[IpAddress, Set]("ip", $doc("user" -> user.id))

  private[security] def recentByIpExists(ip: IpAddress): Fu[Boolean] =
    coll.secondaryPreferred.exists(
      $doc("ip" -> ip, "date" -> $gt(nowInstant minusDays 7)),
    )

  private[security] def recentByPrintExists(fp: FingerPrint): Fu[Boolean] =
    FingerHash(fp) ?? { hash =>
      coll.secondaryPreferred.exists(
        $doc("fp" -> hash, "date" -> $gt(nowInstant minusDays 7)),
      )
    }
}

object Store {

  private[security] case class DedupInfo(_id: String, ip: String, ua: String) {
    def compositeKey = s"$ip $ua"
  }

  // sessions sorted by date desc; keeps the most recent per ip+ua, and keepSessionId
  private[security] def dedupIds(sessions: List[DedupInfo], keepSessionId: String): List[String] =
    sessions
      .groupBy(_.compositeKey)
      .values
      .flatMap(_ drop 1)
      .filter(_._id != keepSessionId)
      .map(_._id)
      .toList

  case class Info(ip: IpAddress, ua: String, fp: Option[FingerHash], date: Instant) {
    def datedIp = Dated(ip, date)
    def datedFp = fp.map { Dated(_, date) }
    def datedUa = Dated(ua, date)
  }

  implicit val fingerHashBSONHandler: BSONHandler[FingerHash] = stringIsoHandler[FingerHash]
  implicit val InfoReader: BSONDocumentReader[Info]           = Macros.reader[Info]
}
