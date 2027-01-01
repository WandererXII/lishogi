package lila.simul

import scala.concurrent.duration._

import play.api.libs.json.Json

import akka.actor.Props

import shogi.variant.Variant

import lila.common.Bus
import lila.common.Debouncer
import lila.game.Game
import lila.game.GameRepo
import lila.hub.actorApi.timeline.Propagate
import lila.hub.actorApi.timeline.SimulCreate
import lila.hub.actorApi.timeline.SimulJoin
import lila.memo.CacheApi._
import lila.rating.PerfType
import lila.socket.Socket.SendToFlag
import lila.user.User
import lila.user.UserRepo

final class SimulApi(
    userRepo: UserRepo,
    gameRepo: GameRepo,
    onGameStart: lila.round.OnStart,
    socket: SimulSocket,
    timeline: lila.hub.actors.Timeline,
    repo: SimulRepo,
    cacheApi: lila.memo.CacheApi,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    system: akka.actor.ActorSystem,
) {

  private val workQueue =
    new lila.hub.DuctSequencers(
      maxSize = 128,
      expiration = 10 minutes,
      timeout = 10 seconds,
      name = "simulApi",
    )

  @volatile private var featuredIds = Set.empty[Simul.ID]

  val allCreatedFeaturable = cacheApi.unit[List[Simul]] {
    _.refreshAfterWrite(30 seconds)
      .buildAsyncFuture { _ =>
        repo.allCreatedFeaturable map { simuls =>
          featuredIds = simuls.view.map(_.id).toSet
          simuls
        }
      }
  }

  def currentHostIds: Fu[Set[String]] = currentHostIdsCache.get {}

  def find  = repo.find _
  def byIds = repo.byIds _

  private val currentHostIdsCache = cacheApi.unit[Set[User.ID]] {
    _.refreshAfterWrite(5 minutes)
      .buildAsyncFuture { _ =>
        repo.allStarted dmap (_.view.map(_.hostId).toSet)
      }
  }

  def create(setup: SimulForm.Setup, me: User): Fu[Simul] = {
    val simul = Simul.make(
      name = setup.name,
      clock = setup.clock,
      variants = setup.actualVariants,
      position = setup.position,
      proMode = setup.proMode,
      host = me,
      color = setup.color,
      text = setup.text,
      estimatedStartAt = setup.estimatedStartAt,
      team = setup.team,
    )
    repo.create(simul, me.hasGames) >>- {
      publish()
      timeline ! (Propagate(SimulCreate(me.id, simul.id, simul.name)) toFollowersOf me.id)
    } inject simul
  }

  // re-reads the simul in the queue, so concurrent joins, accepts or a start aren't overwritten
  def update(simulId: Simul.ID, setup: SimulForm.Setup): Funit =
    workQueue(simulId) {
      repo.findCreated(simulId) flatMap {
        _.filterNot(_.isStarted) ?? { prev =>
          val variants = setup.actualVariants
          val newHostPerf =
            (variants != prev.variants) ?? {
              userRepo byId prev.hostId dmap2 { Simul.hostPerfOf(_, variants) }
            }
          newHostPerf flatMap { perf =>
            update(
              prev.copy(
                name = setup.name,
                clock = setup.clock,
                variants = variants,
                position = setup.position,
                proMode = setup.proMode.some,
                color = setup.color.some,
                text = setup.text,
                estimatedStartAt = setup.estimatedStartAt,
                team = setup.team,
                hostRating = perf.fold(prev.hostRating)(_.intRating),
                hostProvisional = perf.fold(prev.hostProvisional)(_.provisional.some),
                applicants = prev.applicants.filter(a => variants.contains(a.player.variant)),
              ),
            ) >>- socket.edited(simulId)
          }
        }
      }
    }

  def addApplicant(
      simulId: Simul.ID,
      user: User,
      variantKey: String,
      canJoinTeam: String => Fu[Boolean],
  ): Funit =
    workQueue(simulId) {
      repo.findCreated(simulId) flatMap {
        _ ?? { simul =>
          simul.team.fold(fuTrue)(canJoinTeam) flatMap {
            _ ?? update(withApplicant(simul, user, variantKey))
          }
        }
      }
    }

  // simulId:userId of joins already posted to the timeline, so join/withdraw/join posts once
  private val joinPropagated = new lila.memo.ExpireSetMemo(1 day)

  private def withApplicant(simul: Simul, user: User, variantKey: String): Simul =
    if (simul.isFull) simul
    else {
      val updated = Variant(variantKey).filter(simul.variants.contains).fold(simul) { variant =>
        simul addApplicant SimulApplicant.make(
          SimulPlayer.make(
            user,
            variant,
            user.perfs(lila.rating.PerfType.from(variant, hasClock = true)),
          ),
        )
      }
      if (
        !simul.hasApplicant(user.id) && updated.hasApplicant(user.id) &&
        !joinPropagated.get(s"${simul.id}:${user.id}")
      ) {
        joinPropagated.put(s"${simul.id}:${user.id}")
        timeline ! (Propagate(SimulJoin(user.id, simul.id, simul.name)) toFollowersOf user.id)
      }
      updated
    }

  def removeApplicant(simulId: Simul.ID, user: User): Funit =
    WithSimul(repo.findCreated, simulId) { _ removeApplicant user.id }

  def accept(simulId: Simul.ID, userId: String, accepted: Boolean): Funit =
    userRepo byId userId flatMap {
      _ ?? { user =>
        WithSimul(repo.findCreated, simulId) { simul =>
          if (accepted && simul.isFull) simul
          else simul.accept(user.id, accepted)
        }
      }
    }

  def start(simulId: Simul.ID): Funit =
    workQueue(simulId) {
      repo.findCreated(simulId) flatMap {
        _ ?? { simul =>
          simul.start ?? { started =>
            userRepo byId started.hostId orFail s"No such host: ${simul.hostId}" flatMap { host =>
              started.pairings.zipWithIndex.map(makeGame(started, host)).sequenceFu map { games =>
                games.headOption foreach { case (game, _) =>
                  socket.startSimul(simul, game)
                }
                games.foldLeft(started) { case (s, (g, hostColor)) =>
                  s.setPairingHostColor(g.id, hostColor)
                }
              }
            } flatMap { s =>
              update(s) >>- {
                Bus.publish(Simul.OnStart(s), "startSimul")
                currentHostIdsCache.invalidateUnit()
              }
            }
          }
        }
      }
    }

  def onPlayerConnection(game: Game, user: Option[User])(simul: Simul): Unit =
    if (user.exists(simul.isHost) && simul.isRunning) {
      workQueue(simul.id)(repo.setHostGameId(simul, game.id)).unit
      socket.hostIsOn(simul.id, game.id)
    }

  def hostPing(simul: Simul): Funit = workQueue(simul.id)(repo setHostSeenNow simul)

  def abort(simulId: Simul.ID): Funit =
    workQueue(simulId) {
      repo.findCreated(simulId) flatMap {
        _ ?? { simul =>
          (repo remove simul) >>- {
            socket.aborted(simul.id)
            publish()
          }
        }
      }
    }

  def finishGame(game: Game): Funit =
    game.simulId ?? { simulId =>
      workQueue(simulId) {
        repo.findStarted(simulId) flatMap {
          _ ?? { simul =>
            val simul2 = simul.updatePairing(
              game.id,
              _.finish(game.status, game.winnerUserId),
            )
            update(simul2) >>- {
              publish() // the simul list shows the score
              sendScore(simul2)
              if (simul2.isFinished) onComplete(simul2)
            }
          }
        }
      }
    }

  // the host's round page shows the score
  private def sendScore(simul: Simul): Unit =
    Bus.publish(
      lila.hub.actorApi.socket.SendTo(
        simul.hostId,
        lila.socket.Socket.makeMessage(
          "simulScore",
          Json.obj(
            "id"      -> simul.id,
            "wins"    -> simul.wins,
            "draws"   -> simul.draws,
            "losses"  -> simul.losses,
            "ongoing" -> simul.ongoing,
          ),
        ),
      ),
      "socketUsers",
    )

  private def onComplete(simul: Simul): Unit = {
    currentHostIdsCache.invalidateUnit()
    Bus.publish(
      lila.hub.actorApi.socket.SendTo(
        simul.hostId,
        lila.socket.Socket.makeMessage(
          "simulEnd",
          Json.obj(
            "id"   -> simul.id,
            "name" -> simul.name,
          ),
        ),
      ),
      "socketUsers",
    )
  }

  def ejectCheater(userId: String): Unit =
    repo.allNotFinished foreach {
      _ foreach { oldSimul =>
        workQueue(oldSimul.id) {
          repo.findCreated(oldSimul.id) flatMap {
            _ ?? { simul =>
              (simul ejectCheater userId) ?? { simul2 =>
                update(simul2).void
              }
            }
          }
        }
      }
    }

  def idToName(id: Simul.ID): Fu[Option[String]] =
    repo find id dmap2 { _.name }

  private def makeGame(simul: Simul, host: User)(
      pairingAndNumber: (SimulPairing, Int),
  ): Fu[(Game, shogi.Color)] =
    pairingAndNumber match {
      case (pairing, _) =>
        for {
          user <- userRepo byId pairing.player.user orFail s"No user with id ${pairing.player.user}"
          hostColor = pairing.hostColor
          senteUser = hostColor.fold(host, user)
          goteUser  = hostColor.fold(user, host)
          position  = shogi.Position(simul.position, pairing.player.variant)
          clock     = simul.clock.shogiClockOf(hostColor, position.color)
          perfType = PerfType.from(
            pairing.player.variant,
            hasClock = true,
          )
          game1 = Game.make(
            position = position,
            clock = clock.start.some,
            initialSfen = simul.position,
            sentePlayer = lila.game.Player.make(shogi.Sente, senteUser.some, perfType),
            gotePlayer = lila.game.Player.make(shogi.Gote, goteUser.some, perfType),
            mode = shogi.Mode.Casual,
            proMode = ~simul.proMode,
            source = lila.game.Source.Simul,
            notationImport = None,
          )
          game2 =
            game1
              .withId(pairing.gameId)
              .withSimulId(simul.id)
              .start
          _ <-
            (gameRepo insertDenormalized game2) >>-
              onGameStart(game2.id) >>-
              socket.startGame(simul, game2)
        } yield game2 -> hostColor
    }

  private def update(simul: Simul) =
    repo.update(simul) >>- {
      socket.reload(simul.id)
      publish()
    }

  private object publish {
    private val siteMessage = SendToFlag("simul", Json.obj("t" -> "reload"))
    private val debouncer = system.actorOf(
      Props(
        new Debouncer(
          5 seconds,
          { (_: Debouncer.Nothing) =>
            allCreatedFeaturable.invalidateUnit()
            Bus.publish(siteMessage, "sendToFlag")
          },
        ),
      ),
    )
    def apply(): Unit = { debouncer ! Debouncer.Nothing }
  }

  // host presence expires without an event, so open lists are told when the featured set changes
  system.scheduler.scheduleWithFixedDelay(20 seconds, 15 seconds) { () =>
    repo.allCreatedFeaturable foreach { simuls =>
      val ids = simuls.view.map(_.id).toSet
      if (ids != featuredIds) {
        featuredIds = ids
        publish()
      }
    }
  }

  private def WithSimul(
      finding: Simul.ID => Fu[Option[Simul]],
      simulId: Simul.ID,
  )(updating: Simul => Simul): Funit = {
    workQueue(simulId) {
      finding(simulId) flatMap {
        _ ?? { simul =>
          update(updating(simul))
        }
      }
    }
  }
}
