package lila.lobby

import scala.concurrent.duration._

import org.joda.time.DateTime

import lila.common.config._
import lila.db.dsl._
import lila.memo.CacheApi._
import lila.user.User

final class SeekApi(
    config: SeekApi.Config,
    biter: Biter,
    relationApi: lila.relation.RelationApi,
    cacheApi: lila.memo.CacheApi,
)(implicit ec: scala.concurrent.ExecutionContext) {
  import config._

  sealed private trait CacheKey
  private object ForAnon extends CacheKey
  private object ForUser extends CacheKey

  private def allCursor =
    coll
      .find(
        $doc(
          "createdAt" $gt DateTime.now.minusDays(14), // expire index in db for older entries
        ),
      )
      .sort($sort desc "createdAt")
      .cursor[Seek]()

  private val cache = cacheApi[CacheKey, List[Seek]](2, "lobby.seek.list") {
    _.refreshAfterWrite(6 seconds)
      .buildAsyncFuture {
        case ForAnon => allCursor.list(maxPerPage.value)
        case ForUser => allCursor.list(maxHard.value)
      }
  }

  private def cacheClear() = {
    cache invalidate ForAnon
    cache invalidate ForUser
  }

  def forAnon = cache get ForAnon

  def forUser(user: User): Fu[List[Seek]] =
    relationApi.fetchBlocking(user.id) flatMap { blocking =>
      forUser(LobbyUser.make(user, blocking))
    }

  def forUser(user: LobbyUser): Fu[List[Seek]] =
    cache get ForUser map { seeks =>
      noDupsFor(user, seeks.filter(biter.canSee(_, user)))
    }

  private def noDupsFor(user: LobbyUser, seeks: List[Seek]): List[Seek] =
    seeks
      .foldLeft(List.empty[Seek] -> Set.empty[String]) {
        case ((res, h), seek) if seek.user.id == user.id => (seek :: res, h)
        case ((res, h), seek) =>
          val seekH =
            List[Any](
              seek.variant,
              seek.handicap,
              seek.daysPerTurn,
              seek.mode,
              seek.color,
              seek.user.id,
              seek.realRatingRange.fold(true) { range =>
                range.contains(user.ratingAt(seek.perfType))
              },
            ) mkString ","
          if (h contains seekH) (res, h)
          else (seek :: res, h + seekH)
      }
      ._1
      .reverse

  def find(id: String): Fu[Option[Seek]] =
    coll.one[Seek]($id(id))

  def insert(seek: Seek) =
    coll.insert.one(seek) >> findByUser(seek.user.id).flatMap {
      case seeks if seeks.sizeIs <= maxPerUser.value => funit
      case seeks => seeks.drop(maxPerUser.value).map(remove).sequenceFu
    }.void >>- cacheClear()

  def findByUser(userId: String): Fu[List[Seek]] =
    coll
      .find($doc("user.id" -> userId))
      .sort($sort desc "createdAt")
      .cursor[Seek]()
      .list()

  def remove(seek: Seek) =
    coll.delete.one($doc("_id" -> seek.id)).void >>- cacheClear()

  def archive(seek: Seek, gameId: String) = {
    val archiveDoc = Seek.seekBSONHandler.writeTry(seek).get ++ $doc(
      "gameId"     -> gameId,
      "archivedAt" -> DateTime.now,
    )
    archiveColl.insert.one(archiveDoc).void
  }

  // deletes the seek if it's still there; only one caller can get true for a seek
  def claim(seekId: String): Fu[Boolean] =
    coll.delete.one($id(seekId)).map { res =>
      if (res.n > 0) cacheClear()
      res.n > 0
    }

  def findArchived(gameId: String): Fu[Option[Seek]] =
    archiveColl.one[Seek]($doc("gameId" -> gameId))

  // true if the user's seek was there and got deleted
  def removeBy(seekId: String, userId: String): Fu[Boolean] =
    coll.delete
      .one(
        $doc(
          "_id"     -> seekId,
          "user.id" -> userId,
        ),
      )
      .map { res =>
        if (res.n > 0) cacheClear()
        res.n > 0
      }

  def removeByUser(user: User) =
    coll.delete.one($doc("user.id" -> user.id)).void >>- cacheClear()
}

private object SeekApi {

  final class Config(
      val coll: Coll,
      val archiveColl: Coll,
      val maxPerPage: MaxPerPage,
      val maxPerUser: Max,
      val maxHard: Max,
  )
}
