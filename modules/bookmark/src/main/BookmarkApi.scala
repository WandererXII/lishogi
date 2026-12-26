package lila.bookmark

import scala.concurrent.duration._

import akka.stream.scaladsl.Source
import org.joda.time.DateTime
import reactivemongo.akkastream.cursorProducer
import reactivemongo.api.bson._

import lila.db.dsl._
import lila.game.Game
import lila.game.GameRepo
import lila.user.User

case class Bookmark(game: lila.game.Game, user: lila.user.User)

final class BookmarkApi(
    coll: Coll,
    gameRepo: GameRepo,
    gameProxyRepo: lila.round.GameProxyRepo,
    paginator: PaginatorBuilder,
)(implicit ec: scala.concurrent.ExecutionContext, system: akka.actor.ActorSystem) {

  private def exists(gameId: Game.ID, userId: User.ID): Fu[Boolean] =
    coll exists selectId(gameId, userId)

  def exists(game: Game, user: User): Fu[Boolean] =
    if (game.hasBookmarks) exists(game.id, user.id)
    else fuFalse

  def exists(game: Game, user: Option[User]): Fu[Boolean] =
    user.?? { exists(game, _) }

  def filterGameIdsBookmarkedBy(games: Seq[Game], user: Option[User]): Fu[Set[Game.ID]] =
    user ?? { u =>
      val candidateIds = games collect { case g if g.hasBookmarks => g.id }
      candidateIds.nonEmpty ??
        coll.secondaryPreferred
          .distinctEasy[Game.ID, Set]("g", userIdQuery(u.id) ++ $doc("g" $in candidateIds))
    }

  // last bookmarked first, with the date of the bookmark
  def gameIdsByUser(user: User, since: Option[DateTime]): Source[(Game.ID, DateTime), _] =
    coll
      .find(
        userIdQuery(user.id) ++ since.??(s => $doc("d" $gt s)),
        $doc("g" -> true, "d" -> true).some,
      )
      .sort($sort desc "d")
      .cursor[Bdoc]()
      .documentSource()
      .mapConcat { doc =>
        doc.string("g").map(_ -> (doc.getAsOpt[DateTime]("d") | new DateTime(0))).toList
      }

  def removeByGameId(gameId: Game.ID): Funit =
    coll.delete.one($doc("g" -> gameId)).void

  def remove(gameId: Game.ID, userId: User.ID): Funit =
    coll.delete.one(selectId(gameId, userId)).void

  // Sequenced per user so that concurrent toggles (e.g. a double click) run one after
  // the other, and `bm` only moves when a bookmark doc was really added or removed.
  def toggle(gameId: Game.ID, userId: User.ID, to: Option[Boolean] = none): Funit =
    sequencer(userId) {
      exists(gameId, userId) flatMap { e =>
        if (to has e) fuccess(0)
        else if (e) coll.delete.one(selectId(gameId, userId)).dmap(res => if (res.n > 0) -1 else 0)
        else
          gameRepo.exists(gameId) flatMap {
            _ ?? {
              add(gameId, userId, DateTime.now) inject 1 recover lila.db.recoverDuplicateKey(_ => 0)
            }
          }
      } flatMap { inc =>
        (inc != 0) ?? {
          gameRepo.incBookmarks(gameId, inc) >> gameProxyRepo.updateIfPresent(gameId)(
            _.incBookmarks(inc),
          )
        }
      }
    }

  private val sequencer = new lila.hub.DuctSequencers(
    maxSize = 16,
    expiration = 1 minute,
    timeout = 5 seconds,
    name = "bookmark.toggle",
  )

  def countByUser(user: User): Fu[Int] = coll.countSel(userIdQuery(user.id))

  def gamePaginatorByUser(user: User, page: Int) =
    paginator.byUser(user, page) dmap { _.mapResults(_.game) }

  private def add(gameId: Game.ID, userId: User.ID, date: DateTime): Funit =
    coll.insert
      .one(
        $doc(
          "_id" -> makeId(gameId, userId),
          "g"   -> gameId,
          "u"   -> userId,
          "d"   -> date,
        ),
      )
      .void

  private def userIdQuery(userId: User.ID)               = $doc("u" -> userId)
  private def makeId(gameId: Game.ID, userId: User.ID)   = s"$gameId$userId"
  private def selectId(gameId: Game.ID, userId: User.ID) = $id(makeId(gameId, userId))
}
