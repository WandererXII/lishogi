package lila.challenge

import scala.concurrent.duration._

import play.api.Configuration

import com.softwaremill.macwire._

import lila.common.config._
import lila.socket.Socket.GetVersion
import lila.socket.Socket.SocketVersion

@Module
final class Env(
    appConfig: Configuration,
    gameRepo: lila.game.GameRepo,
    userRepo: lila.user.UserRepo,
    onStart: lila.round.OnStart,
    gameCache: lila.game.Cached,
    rematches: lila.game.Rematches,
    idGenerator: lila.game.IdGenerator,
    lightUser: lila.common.LightUser.GetterSync,
    isOnline: lila.socket.IsOnline,
    getTourName: lila.tournament.GetTourName,
    getArrName: lila.tournament.GetArrName,
    db: lila.db.Db,
    cacheApi: lila.memo.CacheApi,
    prefApi: lila.pref.PrefApi,
    relationApi: lila.relation.RelationApi,
    remoteSocketApi: lila.socket.RemoteSocket,
    baseUrl: BaseUrl,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    system: akka.actor.ActorSystem,
) {

  private lazy val maxPlaying = appConfig.get[Max]("setup.max_playing")

  def version(challengeId: Challenge.ID): Fu[SocketVersion] =
    socket.rooms.ask[SocketVersion](challengeId)(GetVersion)

  private lazy val joiner = wire[Joiner]

  lazy val maker = wire[ChallengeMaker]

  lazy val api = wire[ChallengeApi]

  private lazy val socket = wire[ChallengeSocket]

  lazy val granter = wire[ChallengeGranter]

  private lazy val repo = new ChallengeRepo(
    coll = db(CollName("challenge")),
    maxPerUser = maxPlaying,
  )

  lazy val jsonView = wire[JsonView]

  lila.common.Bus.subscribeFuns(
    "tourFinishedOrDeleted" -> { case lila.hub.actorApi.round.TourFinishedOrDeleted(tourId) =>
      api.removeByTourId(tourId).unit
    },
    "arrangementDeleted" -> { case lila.hub.actorApi.round.ArrangementDeleted(tourId, arrId) =>
      api.removeByArrId(tourId, arrId).unit
    },
    "tourPlayerRemoved" -> { case lila.hub.actorApi.round.TourPlayerRemoved(tourId, userId) =>
      api.removeAllByUserInTour(tourId, userId).unit
    },
    "rematchChallengeDelete" -> {
      case lila.hub.actorApi.round.RematchChallengeDelete(gameId, declined) =>
        (if (declined) api.declineByRematchId(gameId) else api.removeByRematchId(gameId)).unit
    },
  )

  system.scheduler.scheduleWithFixedDelay(10 seconds, 3 seconds) { () =>
    api.sweep.unit
  }
}
