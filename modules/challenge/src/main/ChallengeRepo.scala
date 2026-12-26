package lila.challenge

import org.joda.time.DateTime
import reactivemongo.api.Cursor
import reactivemongo.core.errors.DatabaseException

import lila.common.config.Max
import lila.db.dsl._

final private class ChallengeRepo(coll: Coll, maxPerUser: Max)(implicit
    ec: scala.concurrent.ExecutionContext,
) {

  import BSONHandlers._
  import Challenge._

  def byId(id: Challenge.ID) = coll.one[Challenge]($id(id))

  def activeByRematchId(gameId: lila.game.Game.ID) =
    coll.one[Challenge](selectCreatedOrOffline ++ $doc("rematchOf" -> gameId))

  def allActiveByRematchId(gameId: lila.game.Game.ID) =
    coll.list[Challenge](selectCreatedOrOffline ++ $doc("rematchOf" -> gameId))

  def declinedRematch(gameId: lila.game.Game.ID, challengerId: String): Fu[Boolean] =
    coll.exists(
      $doc(
        "challenger.id" -> challengerId,
        "rematchOf"     -> gameId,
        "status"        -> Status.Declined.id,
      ),
    )

  def byIdFor(id: Challenge.ID, dest: lila.user.User) =
    coll.one[Challenge]($id(id) ++ $doc("destUser.id" -> dest.id))

  def activeByTourArrangement(tourId: String, arrId: String) =
    coll.one[Challenge](
      selectCreatedOrOffline ++ $doc("tourInfo.t" -> tourId, "tourInfo.a" -> arrId),
    )

  def exists(id: Challenge.ID) = coll.countSel($id(id)).dmap(0 <)

  // returns false if the challenger has too many pending challenges
  def insert(c: Challenge): Fu[Boolean] =
    c.challengerUserId.??(countCreatedByChallengerId).flatMap { nb =>
      (nb < maxPerUser.value) ??
        coll.insert.one(c).void.recover(lila.db.ignoreDuplicateKey).inject(true)
    }

  // returns whether the challenge was still active and without a destination
  def setDestUser(id: Challenge.ID, destUser: Challenger.Registered): Fu[Boolean] =
    coll.update
      .one(
        selectCreatedOrOffline ++ $id(id) ++ $doc("destUser" $exists false),
        $set("destUser" -> destUser),
      )
      .dmap(_.n > 0)

  def createdByChallengerId(userId: String): Fu[List[Challenge]] =
    coll
      .find(selectCreated ++ $doc("challenger.id" -> userId))
      .sort($doc("createdAt" -> 1))
      .cursor[Challenge]()
      .list()

  def createdByDestId(userId: String): Fu[List[Challenge]] =
    coll
      .find(selectCreated ++ $doc("destUser.id" -> userId))
      .sort($doc("createdAt" -> 1))
      .cursor[Challenge]()
      .list()

  def createdByUserInTour(userId: String, tourId: String): Fu[AllChallenges] =
    coll
      .find(
        selectCreated ++ $doc("tourInfo.t" -> tourId) ++ $or(
          $doc("destUser.id"   -> userId),
          $doc("challenger.id" -> userId),
        ),
      )
      .sort($doc("createdAt" -> 1))
      .cursor[Challenge]()
      .list()
      .map(cs => {
        val (in, out) = cs.partition(c => c.destUserId.exists(_ == userId))
        AllChallenges(in, out)
      })

  def setChallenger(c: Challenge, color: Option[shogi.Color]) =
    coll.update
      .one(
        $id(c.id),
        $set($doc("challenger" -> c.challenger) ++ color.?? { c =>
          $doc("colorChoice" -> Challenge.ColorChoice(c), "finalColor" -> c)
        }),
      )
      .void

  // Created and Offline: an Offline challenge can still be accepted on the web
  private[challenge] def allActiveWithUserId(userId: String): Fu[List[Challenge]] =
    coll.list[Challenge](
      selectCreatedOrOffline ++ $or(
        $doc("challenger.id" -> userId),
        $doc("destUser.id"   -> userId),
      ),
    )

  private[challenge] def allOfTourId(tourId: lila.tournament.Tournament.ID): Fu[List[Challenge]] =
    coll
      .find($doc("tourInfo.t" -> tourId))
      .cursor[Challenge]()
      .list()

  private[challenge] def allByUserInTour(
      tourId: lila.tournament.Tournament.ID,
      userId: lila.user.User.ID,
  ) =
    coll
      .find(
        $doc("tourInfo.t" -> tourId) ++ $or(
          $doc("destUser.id"   -> userId),
          $doc("challenger.id" -> userId),
        ),
      )
      .cursor[Challenge]()
      .list()

  def sameOrigAndDest(c: Challenge): Fu[Option[Challenge]] =
    ~(for {
      challengerId <- c.challengerUserId
      destUserId   <- c.destUserId.ifTrue(c.active)
    } yield coll.one[Challenge](
      selectCreated ++ $doc(
        "challenger.id" -> challengerId,
        "destUser.id"   -> destUserId,
      ) ++ c.tourInfo.fold($doc("tourInfo" $exists false)) { ti =>
        // a tournament challenge only replaces one for the same arrangement
        $doc("tourInfo.t" -> ti.tournamentId, "tourInfo.a" -> ti.arrangementId)
      },
    ))

  private def countCreatedByChallengerId(userId: String): Fu[Int] =
    coll.countSel(selectCreated ++ $doc("challenger.id" -> userId))

  private[challenge] def countCreatedByDestId(userId: String): Fu[Int] =
    coll.countSel(selectCreated ++ $doc("destUser.id" -> userId))

  private[challenge] def realTimeUnseenSince(date: DateTime, max: Int): Fu[List[Challenge]] = {
    val selector = $doc(
      "seenAt" $lt date,
      "status" -> Status.Created.id,
      "timeControl.l" $exists true, // only realtime games
    )
    coll
      .find(selector)
      .hint(coll hint $doc("seenAt" -> 1)) // partial index
      .cursor[Challenge]()
      // list would hide the error of a missing index
      .collect[List](
        max,
        (challenges: List[Challenge], err: Throwable) =>
          err match {
            case e: DatabaseException => Cursor.Fail(e)
            case _                    => Cursor.Cont(challenges)
          },
      )
      .recoverWith { case _: DatabaseException =>
        coll.list[Challenge](selector, max)
      }
  }

  private[challenge] def expired(max: Int): Fu[List[Challenge]] =
    coll.list[Challenge]($doc("expiresAt" $lt DateTime.now), max)

  // only if still Offline: an accept or cancel may have happened since the status was read
  def setSeenAgain(id: Challenge.ID) =
    coll.update
      .one(
        $id(id) ++ $doc("status" -> Status.Offline.id),
        $doc(
          "$set" -> $doc(
            "status"    -> Status.Created.id,
            "seenAt"    -> DateTime.now,
            "expiresAt" -> inTwoWeeks,
          ),
        ),
      )
      .void

  // not for open challenges, so they don't sweep once the first player has joined
  def setSeen(id: Challenge.ID) =
    coll.updateField($id(id) ++ $doc("open" $ne true), "seenAt", DateTime.now).void

  def offline(challenge: Challenge) = setStatus(challenge, Status.Offline, Some(_ plusHours 3))
  def cancel(challenge: Challenge)  = setStatus(challenge, Status.Canceled, Some(_ plusHours 3))
  def decline(challenge: Challenge, reason: Option[DeclineReason]) =
    setStatus(
      challenge,
      Status.Declined,
      Some(_ plusHours 3),
      reason ?? { r => $doc("declineReason" -> r) },
    )
  def accept(challenge: Challenge) = setStatus(challenge, Status.Accepted, Some(_ plusHours 3))

  def statusById(id: Challenge.ID) = coll.primitiveOne[Status]($id(id), "status")

  // returns whether the challenge was still active
  private def setStatus(
      challenge: Challenge,
      status: Status,
      expiresAt: Option[DateTime => DateTime],
      extra: Bdoc = $empty,
  ): Fu[Boolean] =
    coll.update
      .one(
        selectCreatedOrOffline ++ $id(challenge.id),
        $doc(
          "$set" -> $doc(
            "status"    -> status.id,
            "expiresAt" -> expiresAt.fold(inTwoWeeks) { _(DateTime.now) },
          ).++(extra),
        ),
      )
      .dmap(_.n > 0)

  private[challenge] def remove(id: Challenge.ID) = coll.delete.one($id(id)).void

  private val selectCreated          = $doc("status" -> Status.Created.id)
  private val selectCreatedOrOffline = $doc("status" $in List(Status.Created.id, Status.Offline.id))
}
