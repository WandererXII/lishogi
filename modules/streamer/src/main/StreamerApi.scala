package lila.streamer

import scala.concurrent.duration._

import org.joda.time.DateTime
import reactivemongo.api.ReadPreference

import lila.db.dsl._
import lila.memo.CacheApi._
import lila.user.User
import lila.user.UserRepo

final class StreamerApi(
    coll: Coll,
    userRepo: UserRepo,
    cacheApi: lila.memo.CacheApi,
    notifyApi: lila.notify.NotifyApi,
)(implicit ec: scala.concurrent.ExecutionContext) {

  import BsonHandlers._
  private val F = Streamer.BSONFields

  def withColl[A](f: Coll => A): A = f(coll)

  def byId(id: Streamer.Id): Fu[Option[Streamer]]           = coll.byId[Streamer](id.value)
  def byIds(ids: Iterable[Streamer.Id]): Fu[List[Streamer]] = coll.byIds[Streamer](ids.map(_.value))

  def find(username: String): Fu[Option[Streamer.WithUser]] =
    userRepo named username flatMap { _ ?? find }

  def find(user: User): Fu[Option[Streamer.WithUser]] =
    byId(Streamer.Id(user.id)) dmap {
      _ map { Streamer.WithUser(_, user) }
    }

  def findOrInit(user: User): Fu[Option[Streamer.WithUser]] =
    find(user) orElse {
      val s = Streamer.WithUser(Streamer make user, user)
      coll.insert.one(s.streamer) inject s.some
    }

  def withUser(s: Stream): Fu[Option[Streamer.WithUserAndStream]] =
    userRepo named s.streamer.userId dmap {
      _ map { user =>
        Streamer.WithUserAndStream(s.streamer, user, s.some)
      }
    }

  def withUsers(live: LiveStreams): Fu[List[Streamer.WithUserAndStream]] =
    live.streams.map(withUser).sequenceFu.dmap(_.flatten)

  def allListedIds: Fu[Set[Streamer.Id]] = cache.listedIds.getUnit

  def setLiveNow(ids: List[Streamer.Id]): Funit =
    coll.update.one($doc(F.id $in ids), $set(F.liveAt -> DateTime.now), multi = true) >>
      cache.neverStreamedIds.getUnit.map { neverStreamed =>
        if (ids.exists(neverStreamed.contains)) cache.neverStreamedIds.invalidateUnit()
      }

  def update(prev: Streamer, data: StreamerForm.UserData): Funit = {
    val streamer = data(prev)
    val unsets = List(
      streamer.picturePath.isEmpty option F.picturePath,
      streamer.headline.isEmpty option F.headline,
      streamer.description.isEmpty option F.description,
      streamer.twitch.isEmpty option F.twitch,
      streamer.youTube.isEmpty option F.youTube,
    ).flatten
    coll.update
      .one(
        $id(streamer.id),
        $set(
          F.name        -> streamer.name,
          F.picturePath -> streamer.picturePath,
          F.headline    -> streamer.headline,
          F.description -> streamer.description,
          F.twitch      -> streamer.twitch,
          F.youTube     -> streamer.youTube,
          F.listed      -> streamer.listed,
          F.updatedAt   -> streamer.updatedAt,
        ) ++ unsets.nonEmpty.??($unset(unsets)),
      )
      .void >>- cache.listedIds.invalidateUnit()
  }

  def demote(userId: User.ID): Funit =
    coll.update
      .one(
        $id(userId),
        $set(
          F.approvalRequested -> false,
          F.approvalGranted   -> false,
        ),
      )
      .void >>- cache.listedIds.invalidateUnit()

  def create(u: User): Funit =
    coll.insert.one(Streamer make u).void.recover(lila.db.ignoreDuplicateKey)

  def isPotentialStreamer(user: User): Fu[Boolean] =
    cache.listedIds.getUnit.dmap(_ contains Streamer.Id(user.id))

  def hasNeverStreamed(user: User): Fu[Boolean] =
    cache.neverStreamedIds.getUnit.dmap(_ contains Streamer.Id(user.id))

  def isActualStreamer(user: User): Fu[Boolean] =
    isPotentialStreamer(user) >>& !hasNeverStreamed(user)

  object approval {

    def decide(prev: Streamer, decision: Streamer.Decision): Fu[Streamer.ModChange] = {
      val next = prev.approval.after(decision)
      coll.update.one($id(prev.id), $set(F.approval -> next)) >>-
        cache.listedIds.invalidateUnit() inject {
          val change = Streamer.ModChange(
            list = prev.approval.granted != next.granted option next.granted,
            decline = prev.approval.requested && !next.granted && !next.requested,
          )
          if (~change.list) notifyApproved(prev)
          change
        }
    }

    def setTier(streamer: Streamer, tier: Int): Funit =
      coll.updateField($id(streamer.id), F.approvalTier, tier).void

    private def notifyApproved(streamer: Streamer): Unit = {
      import lila.notify.Notification
      notifyApi
        .addNotification(
          Notification.make(
            Notification.Notifies(streamer.userId),
            lila.notify.GenericLink(
              url = "/streamer/edit",
              title = "Listed on /streamer".some,
              text = "Your streamer page is public".some,
              icon = lila.common.Icons.mic,
            ),
          ),
        )
        .>>-(cache.neverStreamedIds.invalidateUnit())
        .unit
    }

    def request(user: User) =
      find(user) flatMap {
        _.filter(s => !s.streamer.approval.granted && s.streamer.completeEnough) ?? { s =>
          coll.update
            .one(
              $id(s.streamer.id),
              $set(F.approvalRequested -> true, F.updatedAt -> DateTime.now),
            )
            .void
        }
      }

    def countRequests: Fu[Int] =
      coll.countSel(
        $doc(
          F.approvalRequested -> true,
          F.approvalIgnored   -> false,
        ),
      )
  }

  def sameChannels(streamer: Streamer): Fu[List[Streamer]] =
    coll
      .find(
        $doc(
          "$or" -> List(
            streamer.twitch.map(_.userId).map { t =>
              // Twitch usernames are case-insensitive, stored ids keep the typed case
              $doc(F.twitchUserId.$regex(s"^${escapeRegex(t)}$$", "i"))
            },
            streamer.youTube.map(_.channelId).map { t =>
              $doc(F.youTubeChannelId -> t)
            },
          ).flatten,
          F.id $ne streamer.userId,
        ),
      )
      .sort($sort desc F.createdAt)
      .cursor[Streamer](readPreference = ReadPreference.secondaryPreferred)
      .list(10)

  private object cache {

    private def selectListedApproved =
      $doc(
        F.listed          -> true,
        F.approvalGranted -> true,
      )

    val listedIds = cacheApi.unit[Set[Streamer.Id]] {
      _.refreshAfterWrite(1 hour)
        .buildAsyncFuture { _ =>
          coll.secondaryPreferred.distinctEasy[Streamer.Id, Set](
            F.id,
            selectListedApproved,
          )
        }
    }

    val neverStreamedIds = cacheApi.unit[Set[Streamer.Id]] {
      _.refreshAfterWrite(1 hour)
        .buildAsyncFuture { _ =>
          coll.secondaryPreferred.distinctEasy[Streamer.Id, Set](
            F.id,
            selectListedApproved ++ $doc(F.liveAt $exists false),
          )
        }
    }
  }
}
