package lila.challenge

import scala.concurrent.duration._

import org.joda.time.DateTime

import lila.common.Bus
import lila.common.config.Max
import lila.game.Game
import lila.game.Pov
import lila.hub.actorApi.socket.SendTo
import lila.memo.CacheApi._
import lila.user.User

final class ChallengeApi(
    repo: ChallengeRepo,
    challengeMaker: ChallengeMaker,
    joiner: Joiner,
    jsonView: JsonView,
    gameRepo: lila.game.GameRepo,
    lightUser: lila.common.LightUser.GetterSync,
    gameCache: lila.game.Cached,
    maxPlaying: Max,
    cacheApi: lila.memo.CacheApi,
    rematches: lila.game.Rematches,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    system: akka.actor.ActorSystem,
) {

  import Challenge._

  def allFor(userId: User.ID): Fu[AllChallenges] =
    createdByDestId(userId) zip createdByChallengerId(userId) dmap (AllChallenges.apply _).tupled

  def createdByUserInTour(userId: User.ID, tourId: String): Fu[AllChallenges] =
    repo.createdByUserInTour(userId, tourId)

  // returns boolean success
  def create(c: Challenge): Fu[Boolean] =
    isLimitedByMaxPlaying(c) flatMap {
      case true => fuFalse
      case false =>
        repo.sameOrigAndDest(c) flatMap {
          case Some(prev) if prev.id == c.id || prev.rematchOf.exists(c.rematchOf.has) => fuTrue
          case Some(prev) => cancel(prev) >> insert(c)
          case None       => insert(c)
        }
    }

  private def insert(c: Challenge): Fu[Boolean] =
    repo.insert(c) addEffect {
      _ ?? {
        uncacheAndNotify(c)
        Bus.publish(Event.Create(c), "challenge")
      }
    }

  def makeTourChallenge(
      tour: lila.tournament.Tournament,
      arr: lila.tournament.Arrangement,
      user: User,
      playersActive: Boolean,
  )(implicit lang: play.api.i18n.Lang): Fu[Challenge] =
    checkTourChallenge(tour, arr, playersActive) >> {
      repo.activeByTourArrangement(tour.id, arr.id) getOrElse {
        for {
          c       <- challengeMaker.makeTourChallenge(tour, arr, user)
          busy    <- tourBusyError(c, user)
          _       <- busy.fold(funit)(fufail(_))
          created <- create(c)
          createdChallenge <-
            if (created) fuccess(c) else fufail(lila.i18n.I18nKeys.failedToCreateChallenge.txt())
        } yield (createdChallenge)
      }
    }

  private def checkTourChallenge(
      tour: lila.tournament.Tournament,
      arr: lila.tournament.Arrangement,
      playersActive: Boolean,
  )(implicit lang: play.api.i18n.Lang): Funit =
    if (!tour.isStarted) fufail(lila.i18n.I18nKeys.tourNotInProgress.txt())
    else if (arr.gameId.isDefined) fufail(lila.i18n.I18nKeys.arrangementHasGame.txt())
    else if (!playersActive) fufail(lila.i18n.I18nKeys.arrangementPlayerLeft.txt())
    else funit

  // in a real-time tournament a player plays one game at a time
  private def currentTourGame(c: Challenge): Fu[Option[Game]] =
    c.tournamentId.ifTrue(c.hasClock) ?? { gameRepo.playingInTour(_, c.userIds) }

  def tourBusyError(c: Challenge, me: User)(implicit lang: play.api.i18n.Lang): Fu[Option[String]] =
    currentTourGame(c) dmap2 { game =>
      def name(player: lila.game.Player) =
        player.userId.fold("?")(id => lightUser(id).fold(id)(_.name))
      game
        .opponentByUserId(me.id)
        .fold(
          lila.i18n.I18nKeys.xIsPlayingY.txt(name(game.sentePlayer), name(game.gotePlayer)),
        )(opponent => lila.i18n.I18nKeys.alreadyPlayingX.txt(name(opponent)))
    }

  def byId = repo byId _

  def activeByIdFor(id: Challenge.ID, dest: User) = repo.byIdFor(id, dest).dmap(_.filter(_.active))

  def onlineByIdFor(id: Challenge.ID, dest: User) = repo.byIdFor(id, dest).dmap(_.filter(_.online))

  val countInFor = cacheApi[User.ID, Int](2048, "challenge.countInFor") {
    _.expireAfterAccess(20 minutes)
      .buildAsyncFuture(repo.countCreatedByDestId)
  }

  def createdByChallengerId = repo createdByChallengerId _

  def createdByDestId = repo createdByDestId _

  def cancel(c: Challenge): Funit = end(c, Event.Cancel(c))(repo.cancel(c))

  private def offline(c: Challenge) = repo.offline(c).void >>- uncacheAndNotify(c)

  private[challenge] def ping(id: Challenge.ID): Funit =
    repo statusById id flatMap {
      case Some(Status.Created) => repo setSeen id
      case Some(Status.Offline) =>
        (repo setSeenAgain id) >> byId(id).map { _ foreach uncacheAndNotify }
      case _ => fuccess(socketReload(id))
    }

  def decline(c: Challenge, reason: Option[DeclineReason] = none): Funit =
    end(c, Event.Decline(c))(repo.decline(c, reason))

  // in the queue, so it can't interleave with an accept
  private def end(c: Challenge, event: Any)(update: => Fu[Boolean]): Funit =
    acceptQueue(update) map { wasActive =>
      if (wasActive) {
        dropRematchOffer(c)
        Bus.publish(event, "challenge")
      }
      uncacheAndNotify(c)
    }

  private def dropRematchOffer(c: Challenge): Unit =
    c.rematchOf.filter(rematches.getOffered(_).exists(_.nextId == c.id)) foreach { gameId =>
      rematches.drop(gameId)
      Bus.publish(
        lila.hub.actorApi.map.TellIfExists(gameId, lila.game.actorApi.RematchOfferDropped),
        "roundSocket",
      )
    }

  private val acceptQueue =
    new lila.hub.DuctSequencer(maxSize = 64, timeout = 5 seconds, "challengeAccept")

  def accept(
      challenge: Challenge,
      user: Option[User],
      sid: Option[String],
      color: Option[shogi.Color] = None,
  ): Fu[Option[Pov]] =
    acceptQueue {
      // challenge was read before the queue, it may have been canceled, declined or joined since
      repo.byId(challenge.id).dmap(_.filter(c => c.active && c.canJoin(user, sid))) flatMap {
        _ ?? { c =>
          if (c.challengerIsOpen) {
            val joined = c.setChallenger(user, sid)
            repo.setChallenger(joined, color) >>- uncacheAndNotify(joined) inject none
          } else
            currentTourGame(c).flatMap {
              _.isEmpty ?? joiner(c, user, color)
            } flatMap {
              _ ?? { pov =>
                (repo accept c) >>- {
                  uncacheAndNotify(c)
                  Bus.publish(Event.Accept(c, user.map(_.id)), "challenge")
                  c.rematchOf foreach { gameId =>
                    rematches.accept(gameId, pov.game)
                    import lila.hub.actorApi.map.TellIfExists
                    import lila.game.actorApi.NotifyRematch
                    lila.common.Bus
                      .publish(TellIfExists(gameId, NotifyRematch(pov.game)), "roundSocket")
                  }
                } inject pov.some
              }
            }
        }
      }
    }

  def sendRematchOf(game: Game, user: User): Fu[Boolean] =
    Pov.ofUserId(game, user.id).filter(_.game.playerCouldRematch) match {
      case None => fuFalse
      // a rematch game was already made, the game page links to it
      case Some(_) if rematches.getAccepted(game.id).isDefined => fuFalse
      // the opponent already offers a rematch, accept it instead of taking over their offer
      case Some(pov) if rematches.isOffering((!pov).ref) =>
        Bus.publish(
          lila.hub.actorApi.map
            .Tell(game.id, lila.hub.actorApi.round.RematchYes(pov.playerId)),
          "roundSocket",
        )
        fuTrue
      case Some(_) =>
        // declined challenges are kept for a while, then the user can ask again
        repo.declinedRematch(game.id, user.id) flatMap {
          case true => fuFalse
          case false =>
            challengeMaker.makeRematchOf(game, user) flatMap {
              _ ?? { c =>
                repo.byId(c.id).flatMap { existing =>
                  existing.isEmpty ?? create(c) addEffect { created =>
                    if (!created && existing.isEmpty) dropRematchOffer(c)
                  }
                }
              }
            }
        }
    }

  def setDestUser(c: Challenge, u: User): Fu[Boolean] = {
    val challenge = c setDestUser u
    isLimitedByMaxPlaying(challenge) flatMap {
      case true  => fuFalse
      case false =>
        // in the queue, so it can't interleave with an accept
        acceptQueue(challenge.destUser ?? { repo.setDestUser(c.id, _) }) addEffect {
          _ ?? {
            uncacheAndNotify(challenge)
            Bus.publish(Event.Create(challenge), "challenge")
          }
        }
    }
  }

  // the rematch was joined in game, no pending rematch challenge of that game is still valid
  def removeByRematchId(id: Challenge.ID) =
    repo.allActiveByRematchId(id) flatMap { cs =>
      lila.common.Future.applySequentially(cs)(remove).void
    }

  def declineByRematchId(id: Challenge.ID) =
    repo.activeByRematchId(id).map2(c => decline(c).void)

  def removeByUserId(userId: User.ID) =
    repo allActiveWithUserId userId flatMap { cs =>
      lila.common.Future.applySequentially(cs)(remove).void
    }

  // canceled and not removed, so that an open challenge page can explain it
  def cancelByTourId(tourId: lila.tournament.Tournament.ID) =
    repo.allOfTourId(tourId) flatMap cancelActive

  def cancelByArrId(tourId: lila.tournament.Tournament.ID, arrId: lila.tournament.Arrangement.ID) =
    repo.activeByTourArrangement(tourId, arrId).map2(c => cancel(c).void)

  def cancelAllByUserInTour(tourId: lila.tournament.Tournament.ID, userId: User.ID) =
    repo.allByUserInTour(tourId, userId) flatMap cancelActive

  private def cancelActive(cs: List[Challenge]): Funit =
    lila.common.Future.applySequentially(cs.filter(_.active))(cancel).void

  def oauthAccept(dest: User, challenge: Challenge): Fu[Option[Game]] =
    challenge.canJoin(dest.some, none) ?? joiner(challenge, dest.some, none).map2(_.game)

  private def isLimitedByMaxPlaying(c: Challenge) =
    if (c.hasClock) fuFalse
    else
      c.userIds
        .map { userId =>
          gameCache.nbPlaying(userId) dmap (maxPlaying <=)
        }
        .sequenceFu
        .dmap(_ exists identity)

  private[challenge] def sweep: Funit =
    repo.realTimeUnseenSince(DateTime.now minusSeconds 20, max = 50).flatMap { cs =>
      lila.common.Future.applySequentially(cs)(offline).void
    } >>
      repo.expired(50).flatMap { cs =>
        lila.common.Future.applySequentially(cs)(remove).void
      }

  private def remove(c: Challenge) =
    repo.remove(c.id) >>- uncacheAndNotify(c)

  private def uncacheAndNotify(c: Challenge): Unit = {
    c.destUserId ?? countInFor.invalidate
    c.destUserId ?? notify
    c.challengerUserId ?? notify
    socketReload(c.id)
  }

  private def socketReload(id: Challenge.ID): Unit =
    socket foreach (_ reload id)

  private def notify(userId: User.ID): Funit =
    for {
      all <- allFor(userId)
    } yield Bus.publish(
      SendTo(userId, lila.socket.Socket.makeMessage("challenges", jsonView(all))),
      "socketUsers",
    )

  // work around circular dependency
  private var socket: Option[ChallengeSocket]               = None
  private[challenge] def registerSocket(s: ChallengeSocket) = { socket = s.some }
}
