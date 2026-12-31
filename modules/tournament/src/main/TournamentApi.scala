package lila.tournament

import scala.concurrent.Promise
import scala.concurrent.duration._
import scala.util.chaining._

import akka.actor.ActorSystem
import akka.actor.Props
import akka.stream.scaladsl._
import org.joda.time.DateTime

import lila.common.Bus
import lila.common.LightUser
import lila.common.config.MaxPerPage
import lila.common.config.MaxPerSecond
import lila.common.paginator.Paginator
import lila.game.Game
import lila.game.GameRepo
import lila.game.LightPov
import lila.game.Pov
import lila.hub.LightTeam
import lila.hub.LightTeam._
import lila.round.actorApi.round.AbortForce
import lila.round.actorApi.round.GoBerserk
import lila.user.User
import lila.user.UserRepo

final class TournamentApi(
    cached: Cached,
    userRepo: UserRepo,
    gameRepo: GameRepo,
    playerRepo: PlayerRepo,
    pairingRepo: PairingRepo,
    arrangementRepo: ArrangementRepo,
    tournamentRepo: TournamentRepo,
    gameMaker: GameMaker,
    pairingSystem: arena.PairingSystem,
    callbacks: TournamentApi.Callbacks,
    tellRound: lila.round.TellRound,
    roundSocket: lila.round.RoundSocket,
    verify: Condition.Verify,
    duelStore: DuelStore,
    pause: Pause,
    cacheApi: lila.memo.CacheApi,
    chatApi: lila.chat.ChatApi,
    lightUserApi: lila.user.LightUserApi,
    proxyRepo: lila.round.GameProxyRepo,
    notifier: Notifier,
    playbanApi: lila.playban.PlaybanApi,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    system: ActorSystem,
) {

  private val workQueue =
    new lila.hub.DuctSequencers(
      maxSize = 256,
      expiration = 1 minute,
      timeout = 10 seconds,
      name = "tournament",
    )

  def get(id: Tournament.ID) = tournamentRepo byId id

  def idToName(id: Tournament.ID): Fu[Option[String]] =
    tournamentRepo.byId(id) dmap2 { _.name }

  def createTournament(
      setup: TournamentSetup,
      me: User,
      myTeams: List[LightTeam],
  ): Fu[Tournament] = {
    val teamBattleByTeam = setup.teamBattleByTeam.filter(id => myTeams.exists(_.id == id))
    val tour = Tournament.make(
      by = Right(me),
      name = setup.name,
      format = setup.realFormat,
      timeControl = setup.timeControlSetup.convert,
      minutes = setup.realMinutes,
      startDate = setup.realStartDate,
      mode = setup.realMode,
      proMode = ~setup.proMode,
      password = setup.password,
      candidatesOnly = ~setup.candidatesOnly,
      maxPlayers = setup.maxPlayers,
      variant = setup.realVariant,
      position = setup.position,
      berserkable = setup.berserkable | true,
      streakable = setup.streakable | true,
      teamBattle = teamBattleByTeam map TeamBattle.init,
      description = setup.description,
      icon = setup.icon.flatMap(lila.common.String.iconSanityCheck),
      hasChat = setup.hasChat | true,
    ) pipe { tour =>
      tour.copy(conditions = setup.conditions.convert(myTeams.view.map(_.pair).toMap))
    }
    tournamentRepo.insert(tour) >> {
      teamBattleByTeam.orElse(tour.conditions.teamMember.map(_.teamId)).?? { teamId =>
        tournamentRepo.setForTeam(tour.id, teamId).void
      }
    } inject tour
  }

  // `old` is what the form was validated against; apply the edit to a fresh read,
  // in sequence with joins and finish, so their writes are not overwritten
  def update(old: Tournament, data: TournamentSetup, myTeams: List[LightTeam]): Funit =
    Sequencing(old.id)(tournamentRepo.byId) { fresh =>
      val joinedSince = fresh.nbPlayers > 0 && old.nbPlayers == 0
      val startsAt    = if (fresh.isCreated) data.startDate | fresh.startsAt else fresh.startsAt
      // the entered finish date holds even if the tournament started in the meantime
      def minutes = data.finishDate
        .ifTrue(fresh.hasArrangements)
        .fold(data.realMinutes)(TournamentForm.minutesBetween(startsAt, _))
      val keepPosition = !fresh.isCreated ||
        (joinedSince && (fresh.mode.rated || data.realVariant != fresh.variant))
      val tour = fresh
        .copy(
          name = data.name | fresh.name,
          timeControl =
            if (fresh.isCreated && !joinedSince) data.timeControlSetup.convert
            else fresh.timeControl,
          minutes = if (fresh.isFinished && !old.isFinished) fresh.minutes else minutes,
          mode = if (joinedSince) fresh.mode else data.realMode,
          variant = if (fresh.isCreated && !joinedSince) data.realVariant else fresh.variant,
          startsAt = startsAt,
          password = data.password,
          candidatesOnly =
            ~data.candidatesOnly || (fresh.candidatesOnly && fresh.candidates.nonEmpty),
          maxPlayers = data.maxPlayers,
          position = if (keepPosition) fresh.position else data.position,
          noBerserk = !(~data.berserkable),
          noStreak = !(~data.streakable),
          proMode = if (joinedSince) fresh.proMode else ~data.proMode,
          description = data.description,
          icon = data.icon.flatMap(lila.common.String.iconSanityCheck),
          hasChat = data.hasChat | true,
        ) pipe { tour =>
        tour.copy(
          conditions = data.conditions
            .convert(myTeams.view.map(_.pair).toMap)
            .copy(teamMember = fresh.conditions.teamMember), // can't change that
          position = tour.position.filterNot(_.initialOf(tour.variant)),
          mode =
            if (tour.position.exists(!_.initialOf(tour.variant))) shogi.Mode.Casual else tour.mode,
        )
      }
      tournamentRepo.update(tour).void >>- {
        cached.invalidateName(tour.id)
        socket.foreach(_.reloadFull(tour.id))
      }
    }

  private val coOrganizerNotifyLimit = new lila.memo.RateLimit[User.ID](
    credits = 50,
    duration = 1 day,
    key = "tournament.coOrganizer.notify",
  )

  // `shown` is the list the form was filled with, so that co-organizers
  // who left since then are not added back
  // returns the requested users that can't be co-organizers
  def setCoOrganizers(
      old: Tournament,
      shown: List[User.ID],
      requested: List[User.ID],
      by: User,
      hasBlocked: (User.ID, User.ID) => Fu[Boolean],
  ): Fu[List[User.ID]] = {
    val candidates = requested.distinct.filterNot(old.isCreator)
    for {
      users <- userRepo.enabledByIds(candidates)
      eligible = users.filterNot(u => u.lame || u.isBot || u.id == User.lishogiId).map(_.id)
      allowed <- eligible.map(id => hasBlocked(id, old.createdBy).dmap(!_ option id)).sequenceFu
      accepted = candidates.filter(allowed.flatten.contains) take Tournament.maxCoOrganizers
      _ <- Sequencing(old.id)(tournamentRepo.byId) { tour =>
        val updated = tour.editCoOrganizers(shown = shown, accepted = accepted)
        tournamentRepo.setCoOrganizers(tour.id, updated) >>- {
          socket.foreach(_.reloadFull(tour.id))
          if (!by.marks.troll) updated.filterNot(tour.isCoOrganizer).foreach { userId =>
            coOrganizerNotifyLimit(by.id) {
              notifier.coOrganizer(tour, userId, tour.createdBy).unit
            }(())
          }
        }
      }
    } yield candidates diff accepted
  }

  def leaveCoOrganizers(tourId: Tournament.ID, userId: User.ID): Funit =
    Sequencing(tourId)(tournamentRepo.byId) { tour =>
      tour.isCoOrganizer(userId) ?? {
        tournamentRepo.setCoOrganizers(tour.id, tour.coOrganizers.filterNot(_ == userId)) >>-
          socket.foreach(_.reloadFull(tour.id))
      }
    }

  def teamBattleUpdate(
      tour: Tournament,
      data: TeamBattle.DataForm.Setup,
      filterExistingTeamIds: Set[TeamID] => Fu[Set[TeamID]],
  ): Fu[Boolean] =
    (tour.isTeamBattle && tour.isArena) ?? filterExistingTeamIds(data.potentialTeamIds)
      .zip(
        playerRepo.teamIds(tour.id),
      )
      .flatMap { case (submitted, joined) =>
        // teams players already joined with can't be removed
        val teamIds = submitted ++ joined
        (teamIds.sizeIs > 1) ?? {
          tournamentRepo.setTeamBattle(tour.id, TeamBattle(teamIds, data.nbLeaders)) >>-
            socket.foreach(_.reloadFull(tour.id)) inject true
        }
      }

  def teamBattleTeamInfo(tour: Tournament, teamId: TeamID): Fu[Option[TeamBattle.TeamInfo]] =
    tour.teamBattle.exists(_ teams teamId) ?? cached.teamInfo.get(tour.id -> teamId)

  private val hadPairings = new lila.memo.ExpireSetMemo(1 hour)

  private[tournament] def makePairings(
      forTour: Tournament,
      users: WaitingUsers,
      smallTourNbActivePlayers: Option[Int],
  ): Funit =
    (users.size > 1 && forTour.isArena && (
      !hadPairings.get(forTour.id) ||
        users.haveWaitedEnough ||
        smallTourNbActivePlayers.exists(_ <= users.size * 1.5)
    )) ??
      Sequencing(forTour.id)(tournamentRepo.startedById) { tour =>
        cached
          .ranking(tour)
          .mon(_.tournament.pairing.createRanking)
          .flatMap { ranking =>
            pairingSystem
              .createPairings(tour, users, ranking, smallTourNbActivePlayers)
              .mon(_.tournament.pairing.createPairings)
              .flatMap {
                case Nil => funit
                case pairings =>
                  hadPairings put tour.id
                  makePlayerMap(tour.id, pairings.flatMap(_.users))
                    .mon(_.tournament.pairing.createPlayerMap)
                    .flatMap { playersMap =>
                      pairings
                        .map { pairing =>
                          pairingRepo.insert(pairing) >>
                            gameMaker
                              .autoPairing(tour, pairing, playersMap, ranking)
                              .mon(_.tournament.pairing.createAutoPairing)
                              .map { game => socket.foreach(_.startGame(tour.id, game)) }
                        }
                        .sequenceFu
                        .mon(_.tournament.pairing.createInserts) >>
                        featureOneOf(tour, pairings, ranking)
                          .mon(_.tournament.pairing.createFeature) >>-
                        lila.mon.tournament.pairing.batchSize.record(pairings.size).unit
                    }
              }
          }
          .monSuccess(_.tournament.pairing.create)
          .chronometer
          .logIfSlow(100, logger)(_ => s"Pairings for https://lishogi.org/tournament/${tour.id}")
          .result
      }

  private def featureOneOf(tour: Tournament, pairings: Pairings, ranking: Ranking): Funit =
    tour.featuredId.ifTrue(pairings.nonEmpty) ?? pairingRepo.byId map2
      RankedPairing(ranking) map (_.flatten) flatMap { curOption =>
        pairings.flatMap(RankedPairing(ranking)).sortBy(_.bestRank).headOption ?? { bestCandidate =>
          def switch = tournamentRepo.setFeaturedGameId(tour.id, bestCandidate.pairing.gameId)
          curOption.filter(_.pairing.playing) match {
            case Some(current) if bestCandidate.bestRank < current.bestRank => switch
            case Some(_)                                                    => funit
            case _                                                          => switch
          }
        }
      }

  private[tournament] def start(oldTour: Tournament): Funit =
    Sequencing(oldTour.id)(tournamentRepo.createdById) { tour =>
      tournamentRepo.setStatus(tour.id, Status.Started) >>-
        socket.foreach(_.reload(tour.id))
    }

  private[tournament] def destroy(tour: Tournament): Funit =
    tournamentRepo.remove(tour).void >>
      (if (tour.isArena) pairingRepo.removeByTour(tour.id)
       else arrangementRepo.removeByTour(tour.id)) >>
      playerRepo.removeByTour(tour.id) >> chatApi.deleteChat(
        lila.chat.Chat.Id(tour.id),
      ) >>- {
        socket.foreach(_.reload(tour.id))
        Bus.publish(
          lila.hub.actorApi.round.TourFinishedOrDeleted(tour.id),
          "tourFinishedOrDeleted",
        )
      }

  private[tournament] def finish(oldTour: Tournament): Funit =
    Sequencing(oldTour.id)(tournamentRepo.startedById) { tour =>
      (if (tour.isArena) pairingRepo.count(tour.id)
       else arrangementRepo.countWithGame(tour.id)) flatMap {
        case 0 => destroy(tour)
        case _ =>
          for {
            _ <- tournamentRepo.setStatus(tour.id, Status.Finished)
            _ <- tour.candidates.nonEmpty ?? tournamentRepo.clearCandidates(tour.id)
            _ <- playerRepo unWithdraw tour.id
            _ <-
              if (tour.isArena) pairingRepo.removePlaying(tour.id)
              else if (tour.isOrganized) arrangementRepo.clearUnfinished(tour.id)
              else arrangementRepo.removeUnfinished(tour.id)
            winner <- playerRepo winner tour.id
            _      <- winner.??(p => tournamentRepo.setWinnerId(tour.id, p.userId))
          } yield {
            callbacks.clearJsonViewCache(tour)
            socket.foreach(_.finish(tour.id))
            playerRepo withPoints tour.id foreach {
              _ foreach { p =>
                userRepo.incToints(p.userId, p.score)
              }
            }
            Bus.publish(
              lila.hub.actorApi.round.TourFinishedOrDeleted(tour.id),
              "tourFinishedOrDeleted",
            )
            callbacks.indexLeaderboard(tour).logFailure(logger, _ => s"${tour.id} indexLeaderboard")
            callbacks.clearWinnersCache(tour)
            callbacks.clearTrophyCache(tour)
            duelStore.remove(tour)
          }
      }
    }

  private[tournament] val arenaKillSchedule = scala.collection.mutable.Set.empty[Tournament.ID]

  def kill(tour: Tournament): Funit = {
    if (tour.isStarted && tour.isArena) fuccess(arenaKillSchedule add tour.id).void
    else if (tour.isStarted || tour.isCreated)
      Sequencing(tour.id)(tournamentRepo.enterableById)(destroy)
    else funit
  }

  def verdicts(
      tour: Tournament,
      me: Option[User],
      getUserTeamIds: User.ID => Fu[List[TeamID]],
  ): Fu[Condition.All.WithVerdicts] =
    me match {
      case None => fuccess(tour.conditions.accepted)
      case Some(user) =>
        {
          tour.isStarted ?? playerRepo.exists(tour.id, user.id)
        } flatMap {
          // existing players keep their place, but must still be in the team of a team-only tournament
          case true =>
            tour.conditions.accepted.list.map {
              case Condition.WithVerdict(c: Condition.TeamMember, _) =>
                c(user, getUserTeamIds) map c.withVerdict
              case wv => fuccess(wv)
            }.sequenceFu dmap Condition.All.WithVerdicts.apply
          case _ => verify(tour.conditions, user, tour.perfType, getUserTeamIds)
        }
    }

  def closeJoining(
      tourId: Tournament.ID,
      close: Boolean,
      by: User.ID,
  ): Funit = Sequencing(tourId)(tournamentRepo.enterableById) { tour =>
    tour.isOrganizer(by) ??
      tournamentRepo.setClosed(tour.id, close) >>-
      socket.foreach(_.reload(tour.id))
  }

  def processCandidate(
      tourId: Tournament.ID,
      userId: User.ID,
      accept: Boolean,
      by: User.ID,
  ): Funit =
    Sequencing(tourId)(tournamentRepo.enterableById) { tour =>
      val askedToJoin = tour.candidates.contains(userId) || tour.denied.contains(userId)
      // a kicked player still has a document, so readmitting them takes no extra place
      def hasRoom = if (!accept || tour.notFull) fuTrue else playerRepo.exists(tour.id, userId)
      // co-organizers can't deny the creator
      def allowed = accept || tour.isCreator(by) || !tour.isCreator(userId)
      def canProcess =
        if (askedToJoin && allowed) hasRoom
        else fuFalse // e.g. already processed by another organizer
      tour.isOrganizer(by) ?? canProcess.flatMap {
        case false => fuccess(socket.foreach(_.reloadUsers(tour.id, List(by))))
        case true =>
          userRepo.byId(userId) flatMap {
            _ ?? { user =>
              val updatedCandidates = tour.candidates.filterNot(_ == user.id)
              def canPlay =
                if (user.disabled || user.lame || user.isBot) fuFalse
                else !playbanApi.hasCurrentBan(user.id)
              if (accept) canPlay flatMap {
                case false =>
                  tournamentRepo.setProcessedCandidate(
                    tour.id,
                    candidates = updatedCandidates,
                    denied = tour.denied,
                  ) >>- socket.foreach(_.reloadUsers(tour.id, userId :: tour.organizerIds))
                case true =>
                  playerRepo.join(
                    tour.id,
                    user,
                    tour.perfType,
                    none,
                    useOrder = tour.isRobin,
                  ) >> tournamentRepo.setProcessedCandidate(
                    tour.id,
                    candidates = updatedCandidates,
                    denied = tour.denied.filterNot(_ == user.id),
                  ) >> updateNbPlayers(tour.id) >>- {
                    if (tour.hasArrangements) cached.arrangement.invalidatePlayers(tour.id)
                    socket.foreach(_.reload(tour.id))
                  }
              }
              else
                tournamentRepo.setProcessedCandidate(
                  tour.id,
                  candidates = updatedCandidates,
                  denied = if (tour.denied.contains(userId)) tour.denied else userId :: tour.denied,
                ) >>- socket.foreach(_.reloadUsers(tour.id, userId :: tour.organizerIds))
            }
          }
      }
    }

  private[tournament] def join(
      tourId: Tournament.ID,
      me: User,
      password: Option[String],
      withTeamId: Option[String],
      getUserTeamIds: User.ID => Fu[List[TeamID]],
      isLeader: Boolean,
      promise: Option[Promise[Boolean]],
  ): Funit =
    Sequencing(tourId)(tournamentRepo.enterableById) { tour =>
      playerRepo.exists(tour.id, me.id) flatMap { playerExists =>
        val fuJoined =
          if (
            ((tour.password == password && !tour.closed && tour.notFull) || playerExists) &&
            !tour.denied.contains(me.id) && !tour.candidates.contains(me.id)
          ) {
            verdicts(tour, me.some, getUserTeamIds) flatMap {
              _.accepted ?? {
                pause.canJoin(me.id, tour) ?? {
                  def proceedAsCandidate =
                    !tour.candidatesFull ?? (tournamentRepo.setCandidates(
                      tour.id,
                      me.id :: tour.candidates,
                    ) >>-
                      socket.foreach(
                        _.reloadUsers(tour.id, me.id :: tour.organizerIds),
                      )) inject !tour.candidatesFull
                  def proceedWithTeam(team: Option[String]) =
                    playerRepo.join(
                      tour.id,
                      me,
                      tour.perfType,
                      team,
                      useOrder = tour.isRobin,
                    ) >>
                      updateNbPlayers(tour.id) >>- {
                        if (tour.hasArrangements) cached.arrangement.invalidatePlayers(tour.id)
                        socket.foreach(_.reload(tour.id))
                      } inject true
                  if (tour.candidatesOnly && !playerExists)
                    proceedAsCandidate
                  else
                    withTeamId match {
                      case _ if tour.isTeamBattle && playerExists =>
                        playerRepo.find(tour.id, me.id) flatMap {
                          _.flatMap(_.team).filter(t => withTeamId.forall(_ == t)) ?? { team =>
                            getUserTeamIds(me.id) flatMap { myTeams =>
                              if (myTeams has team) proceedWithTeam(none)
                              else fuccess(false)
                            }
                          }
                        }
                      case None if tour.isTeamBattle => fuccess(false)
                      case None                      => proceedWithTeam(none)
                      case Some(team) =>
                        tour.teamBattle match {
                          case Some(battle) if battle.teams contains team =>
                            getUserTeamIds(me.id) flatMap { myTeams =>
                              if (myTeams has team) proceedWithTeam(team.some)
                              else fuccess(false)
                            }
                          case _ => fuccess(false)
                        }
                    }
                }
              }
            }
          } else {
            socket.foreach(_.reload(tour.id))
            fuccess(false)
          }
        fuJoined map { joined =>
          withTeamId.ifTrue(joined && isLeader && tour.isTeamBattle) foreach {
            tournamentRepo.setForTeam(tour.id, _)
          }
          promise.foreach(_ success joined)
        }
      }
    }

  def joinWithResult(
      tourId: Tournament.ID,
      me: User,
      password: Option[String],
      teamId: Option[String],
      getUserTeamIds: User.ID => Fu[List[TeamID]],
      isLeader: Boolean,
  ): Fu[Boolean] = {
    val promise = Promise[Boolean]()
    join(tourId, me, password, teamId, getUserTeamIds, isLeader, promise.some)
    promise.future.withTimeoutDefault(5.seconds, false)
  }

  private def makePlayerMap(tourId: Tournament.ID, users: List[User.ID]): Fu[Map[User.ID, Player]] =
    playerRepo
      .byTourAndUserIds(tourId, users)
      .map {
        _.view
          .map { player =>
            player.userId -> player
          }
          .toMap
      }

  def getArrangementById(tour: Tournament, arrId: Arrangement.ID): Fu[Option[Arrangement]] =
    arrangementRepo
      .byId(arrId)
      .orElse(createRobinArrangement(tour, arrId))
      .dmap(_.filter(_.tourId == tour.id))

  def arrangementPlayersActive(tour: Tournament, arr: Arrangement): Fu[Boolean] =
    playerRepo.existsActiveAll(tour.id, arr.userIds)

  private def createRobinArrangement(
      tour: Tournament,
      arrId: Arrangement.ID,
  ): Fu[Option[Arrangement]] =
    tour.isRobin ?? {
      Arrangement.RobinId.parseId(arrId) ?? { robinId =>
        val properId = robinId.makeId
        (
          fuccess(properId == arrId) >>&
            fuccess(tour.id == robinId.tourId) >>&
            playerRepo.existsActiveAll(tour.id, robinId.userIdList)
        ) map { isValid =>
          isValid ?? {
            Arrangement(
              id = properId,
              tourId = tour.id,
              user1 = Arrangement
                .User(
                  id = robinId.user1Id,
                )
                .some,
              user2 = Arrangement
                .User(
                  id = robinId.user2Id,
                )
                .some,
            ).some
          }
        }
      }
    }

  private[tournament] def arrangementSetTime(
      tourId: Tournament.ID,
      arrId: Arrangement.ID,
      userId: User.ID,
      dateTime: Option[DateTime],
  ): Funit =
    Sequencing(tourId)(tournamentRepo.enterableById) { tour =>
      getArrangementById(tour, arrId) flatMap {
        _ ?? { arr =>
          (arr.hasUser(userId) && !arr.hasGame && !arr.lockedScheduledAt &&
            dateTime.forall(tour.acceptsGameTime)) ?? {
            val updated      = arr.setScheduledAt(userId, dateTime)
            val scheduledSet = arr.scheduledAt.isEmpty && updated.scheduledAt.isDefined
            arrangementRepo.update(updated) >>- cached.arrangement.invalidateArrangements(
              tour.id,
            ) >>- socket
              .foreach(_.arrangementChange(updated)) >>- {
              if (scheduledSet) {
                notifier.arrangementsAgreedTimeCache.put(
                  updated.id,
                )
                notifier
                  .arrangementConfirmation(updated, userId)
                  .unit
              }
            }
          }
        }
      }
    }

  private[tournament] def organizedArrangementSet(
      tourId: Tournament.ID,
      arrIdOpt: Option[Arrangement.ID],
      settings: Arrangement.Settings,
      userId: User.ID,
  ): Funit =
    Sequencing(tourId)(tournamentRepo.enterableById) { tour =>
      (tour.isOrganizer(userId) && tour.isOrganized) ?? {
        (arrIdOpt.fold {
          arrangementRepo.countByTour(tour.id) map { count =>
            (count < Format.Organized.maxGames) ?? {
              Arrangement(
                id = lila.common.ThreadLocalRandom.nextString(8),
                tourId = tour.id,
                user1 = none,
                user2 = none,
              ).some
            }
          }
        } { arrangementRepo.byIdAndTour(_, tour.id) }) flatMap {
          _ ?? { arr =>
            val newUserIds = settings.userIds.filterNot(arr.hasUser)
            (fuccess(settings.userIds.distinct == settings.userIds) >>&
              (fuccess(newUserIds.isEmpty) >>| playerRepo.existsActiveAll(
                tourId,
                newUserIds,
              ))) flatMap { playersExist =>
              (playersExist) ?? {
                val updated = arr.setSettings(
                  settings.copy(scheduledAt =
                    settings.scheduledAt.filterNot(_ isBefore tour.startsAt),
                  ),
                )
                arrangementRepo.update(updated) >>- cached.arrangement.invalidateArrangements(
                  tourId,
                ) >>- cached.arrangementNameCache.invalidate(updated.id) >>- socket
                  .foreach(_.arrangementChange(updated))
              }
            }
          }
        }
      }
    }

  private[tournament] def organizedArrangementDelete(
      tourId: Tournament.ID,
      arrId: Arrangement.ID,
      userId: User.ID,
  ): Funit =
    Sequencing(tourId)(tournamentRepo.enterableById) { tour =>
      (tour.isOrganized && tour.isOrganizer(userId)) ?? {
        arrangementRepo.byIdAndTour(arrId, tour.id) flatMap {
          _ ?? { arr =>
            (!arr.hasGame) ?? {
              arrangementRepo.delete(arr.id) >>-
                cached.arrangement.invalidateArrangements(tour.id) >>-
                {
                  socket.foreach(_.reload(tour.id))
                  Bus.publish(
                    lila.hub.actorApi.round.ArrangementDeleted(tour.id, arr.id),
                    "arrangementDeleted",
                  )
                }
            }
          }
        }
      }
    }

  private[tournament] def arrangementAnnulGame(
      tourId: Tournament.ID,
      arrId: Arrangement.ID,
      gameId: Game.ID,
      userId: User.ID,
  ): Funit =
    Sequencing(tourId)(tournamentRepo.enterableById) { tour =>
      tour.isOrganizer(userId) ?? {
        arrangementRepo.byIdAndTour(arrId, tour.id) flatMap {
          _ ?? { arr =>
            (arr.gameId.has(gameId)) ?? {
              (arrangementRepo.update(arr.annulGame) >> {
                arr.finished ?? arr.userIds
                  .map { userId =>
                    playerRepo.update(arr.tourId, userId) { p =>
                      val points = arr.points | Arrangement.Points.default
                      val score =
                        if (arr.winner.exists(_ == p.userId)) points.win
                        else if (arr.winner.isEmpty) points.draw
                        else points.loss

                      fuccess(
                        p.copy(
                          score = p.score - score,
                        ),
                      )
                    }
                  }
                  .sequenceFu
                  .void
              }) >>- {
                // an annulled game that is still running must not go on as a rated game
                if (!arr.finished) tellRound(gameId, AbortForce)
                cached.arrangement.invalidateArrangements(tour.id)
                cached.arrangement.invalidatePlayers(tour.id)
                updateTournamentStanding(tour)
                socket.foreach(_.reload(tour.id))
              }
            }
          }
        }
      }
    }

  def pageOf(tour: Tournament, userId: User.ID): Fu[Option[Int]] =
    cached ranking tour map {
      _ get userId map { rank =>
        rank / 10 + 1
      }
    }

  private def updateNbPlayers(tourId: Tournament.ID): Funit =
    playerRepo count tourId flatMap { tournamentRepo.setNbPlayers(tourId, _) }

  def selfPause(tourId: Tournament.ID, userId: User.ID): Funit =
    withdraw(tourId, userId, isPause = true, isStalling = false, isForced = false)

  private def stallPause(tourId: Tournament.ID, userId: User.ID): Funit =
    withdraw(tourId, userId, isPause = false, isStalling = true, isForced = false)

  private def withdraw(
      tourId: Tournament.ID,
      userId: User.ID,
      isPause: Boolean,
      isStalling: Boolean,
      isForced: Boolean,
  ): Funit =
    Sequencing(tourId)(tournamentRepo.enterableById) {
      case tour if tour.candidates.contains(userId) =>
        tournamentRepo.setCandidates(tour.id, tour.candidates.filterNot(_ == userId)) >>- socket
          .foreach(
            _.reloadUsers(tour.id, userId :: tour.organizerIds),
          )
      case tour if tour.isCreated =>
        playerRepo.remove(tour.id, userId) >> updateNbPlayers(tour.id) >>- {
          if (tour.hasArrangements) cached.arrangement.invalidatePlayers(tour.id)
          socket.foreach(_.reload(tour.id))
        }
      case tour if (tour.isStarted && (tour.isArena || isForced)) =>
        for {
          _ <- playerRepo.withdraw(tour.id, userId)
          pausable <-
            if (isPause) cached.ranking(tour).map { _ get userId exists (7 >) }
            else
              fuccess(isStalling)
        } yield {
          if (tour.hasArrangements) {
            cached.arrangement.invalidatePlayers(tour.id)
            Bus.publish(
              lila.hub.actorApi.round.TourPlayerRemoved(tour.id, userId),
              "tourPlayerRemoved",
            )
          }
          if (pausable) pause.add(userId)
          socket.foreach(_.reload(tour.id))
        }
      case _ => funit
    }

  def withdrawAll(user: User): Funit =
    tournamentRepo.withdrawableIds(user.id) flatMap {
      _.map {
        withdraw(_, user.id, isPause = false, isStalling = false, isForced = true)
      }.sequenceFu.void
    }

  private[tournament] def berserk(gameId: Game.ID, userId: User.ID): Funit =
    proxyRepo game gameId flatMap {
      _.filter(_.berserkable) ?? { game =>
        game.tournamentId ?? { tourId =>
          Sequencing(tourId)(tournamentRepo.startedById) { tour =>
            tour.berserkable ?? pairingRepo.findPlaying(tour.id, userId).flatMap {
              case Some(pairing) if !pairing.berserkOf(userId) =>
                (pairing colorOf userId) ?? { color =>
                  roundSocket.rounds.ask(gameId) { GoBerserk(color, _) } flatMap {
                    _ ?? pairingRepo.setBerserk(pairing, userId)
                  }
                }
              case _ => funit
            }
          }
        }
      }
    }

  // only needed for arrangement games
  private[tournament] def startGame(game: Game): Funit =
    (for {
      userIds <- game.twoUserIds
      tourId  <- game.tournamentId
      arrId   <- game.arrangementId
    } yield ((tourId, arrId, userIds))) ?? { case (tourId, arrId, userIds) =>
      workQueue(tourId) {
        tournamentRepo.byId(tourId) flatMap {
          case Some(tour) if tour.isStarted =>
            getArrangementById(tour, arrId) flatMap {
              _ ?? { arr =>
                val mustNotCount =
                  fuccess(
                    arr.gameId.exists(_ != game.id) ||
                      !arr.hasUser(userIds._1) || !arr.hasUser(userIds._2),
                  ) >>|
                    playerRepo.existsActiveAll(tour.id, List(userIds._1, userIds._2)).dmap(!_)
                mustNotCount flatMap {
                  case true =>
                    tellRound(game.id, AbortForce)
                    funit
                  case false =>
                    val user1Color =
                      if (game.player(shogi.Color.Sente).userId == arr.user1.map(_.id))
                        shogi.Color.Sente
                      else shogi.Color.Gote
                    val started = arr.startGame(game.id, user1Color)
                    arrangementRepo.update(started) >>- {
                      cached.arrangement.invalidateArrangements(tour.id)
                      socket.foreach { s =>
                        s.arrangementChange(started)
                        s.reloadUsers(tour.id, userIds._1 :: userIds._2 :: tour.organizerIds)
                      }
                    }
                }
              }
            }
          case _ =>
            tellRound(game.id, AbortForce)
            funit
        }
      }
    }

  private[tournament] def finishGame(game: Game): Funit =
    game.tournamentId ?? { tourId =>
      Sequencing(tourId)(tournamentRepo.startedById) { tour =>
        game.arrangementId.fold(
          pairingRepo
            .finish(game) >> game.userIds
            .map(updateArenaPlayer(tour, game.some))
            .sequenceFu
            .void >>- {
            duelStore.remove(game)
            socket.foreach(_.reload(tour.id))
            updateTournamentStanding(tour)
            withdrawNonMover(game)
          },
        ) { arrId =>
          arrangementRepo.byId(arrId) flatMap {
            _.filter(_.gameId.has(game.id)) ?? { arr =>
              arrangementRepo.finish(game, arr) >>
                game.userIds
                  .map(updateArrangementPlayer(tour, game.some, arr))
                  .sequenceFu
                  .void >>- {
                  cached.arrangement.invalidateArrangements(tour.id)
                  cached.arrangement.invalidatePlayers(tour.id)
                  socket.foreach(_.reload(tour.id))
                  updateTournamentStanding(tour)
                }
            }
          }
        }
      }
    }

  private[tournament] def sittingDetected(game: Game, player: User.ID): Funit =
    game.tournamentId.ifTrue(game.arrangementId.isEmpty) ?? { stallPause(_, player) }

  private def updateArrangementPlayer(
      tour: Tournament,
      finishing: Option[Game],
      arr: Arrangement,
  )(userId: User.ID): Funit =
    tour.mode.rated ?? { userRepo.perfOf(userId, tour.perfType) } flatMap { perf =>
      playerRepo.update(tour.id, userId) { player =>
        val score: Int = finishing.filter(_.finished) ?? { g =>
          val points = arr.points | Arrangement.Points.default
          if (g.winnerUserId.exists(_ == player.userId)) points.win
          else if (g.winner.isEmpty) points.draw
          else points.loss
        }
        fuccess(
          player.copy(
            score = player.score + score,
            rating = perf.fold(player.rating)(_.intRating),
            provisional = perf.fold(player.provisional)(_.provisional),
          ),
        )
      }
    }

  private def updateArenaPlayer(
      tour: Tournament,
      finishing: Option[Game],
  )(userId: User.ID): Funit =
    tour.mode.rated ?? { userRepo.perfOf(userId, tour.perfType) } flatMap { perf =>
      playerRepo.update(tour.id, userId) { player =>
        cached.sheet.update(tour, player.userId) map { sheet =>
          player.copy(
            score = sheet.total,
            fire = tour.streakable && sheet.onFire,
            rating = perf.fold(player.rating)(_.intRating),
            provisional = perf.fold(player.provisional)(_.provisional),
            performance = {
              for {
                g           <- finishing
                performance <- performanceOf(g, player.userId).map(_.toDouble)
                nbGames = sheet.scores.size
                if nbGames > 0
              } yield Math.round {
                player.performance * (nbGames - 1) / nbGames + performance / nbGames
              } toInt
            } | player.performance,
          )
        }
      }
    }

  private def performanceOf(g: Game, userId: String): Option[Int] =
    for {
      opponent       <- g.opponentByUserId(userId)
      opponentRating <- opponent.rating
      multiplier = g.winnerUserId.??(winner => if (winner == userId) 1 else -1)
    } yield opponentRating + 500 * multiplier

  private def withdrawNonMover(game: Game): Unit =
    if (game.status == shogi.Status.NoStart && game.arrangementId.isEmpty) for {
      tourId <- game.tournamentId
      player <- game.playerWhoDidNotMove
      userId <- player.userId
    } withdraw(tourId, userId, isPause = false, isStalling = false, isForced = false)

  def pausePlaybanned(userId: User.ID) =
    tournamentRepo.withdrawableIds(userId, onlyArena = true) flatMap {
      _.map { tourId =>
        Sequencing(tourId)(tournamentRepo.enterableById) { tour =>
          playerRepo.withdraw(tour.id, userId) >>- socket.foreach(_.reload(tour.id))
        }
      }.sequenceFu.void
    }

  private[tournament] def kickFromTeam(teamId: TeamID, userId: User.ID): Funit =
    tournamentRepo.withdrawableIds(userId, teamId = teamId.some) flatMap {
      _.map { tourId =>
        Sequencing(tourId)(tournamentRepo.enterableById) { tour =>
          playerRepo.find(tour.id, userId) flatMap { player =>
            // in a team battle, only the members playing for the kicking team
            val concerned = !tour.isTeamBattle ||
              tour.conditions.teamMember.exists(_.teamId == teamId) ||
              player.exists(_.team has teamId)
            concerned ?? {
              val fu =
                if (tour.isCreated) playerRepo.remove(tour.id, userId)
                else playerRepo.withdraw(tour.id, userId)
              fu >> updateNbPlayers(tourId) >>- {
                if (tour.hasArrangements) {
                  cached.arrangement.invalidatePlayers(tour.id)
                  if (tour.isStarted)
                    Bus.publish(
                      lila.hub.actorApi.round.TourPlayerRemoved(tour.id, userId),
                      "tourPlayerRemoved",
                    )
                }
                socket.foreach(_.reload(tour.id))
              }
            }
          }
        }
      }.sequenceFu.void
    }

  def kickFromTour(
      tourId: Tournament.ID,
      userId: User.ID,
      by: User.ID,
  ): Funit =
    Sequencing(tourId)(tournamentRepo.enterableById) { tour =>
      // co-organizers can't kick the creator
      def canKick = tour.isCreator(by) || (tour.isCoOrganizer(by) && !tour.isCreator(userId))
      (canKick && !tour.denied.contains(userId)) ?? {
        playerRepo.exists(tour.id, userId) flatMap { exists =>
          exists ?? {
            kickOrRemove(tour, userId) >> {
              if (tour.isStarted) {
                if (tour.isArena)
                  pairingRepo.findPlaying(tour.id, userId).map {
                    _ foreach { currentPairing =>
                      tellRound(currentPairing.gameId, AbortForce)
                    }
                  }
                else
                  arrangementRepo.findPlaying(tour.id, userId) map { curArrangements =>
                    curArrangements foreach { curArrangement =>
                      curArrangement.gameId foreach { tellRound(_, AbortForce) }
                    }
                  }
              } else updateNbPlayers(tour.id)
            } >>
              tournamentRepo.setDenied(tour.id, userId :: tour.denied) >>- {
                Bus.publish(
                  lila.hub.actorApi.round.TourPlayerRemoved(tour.id, userId),
                  "tourPlayerRemoved",
                )
                if (tour.hasArrangements) cached.arrangement.invalidatePlayers(tour.id)
                socket.foreach(_.reload(tour.id))
              }
          }
        }
      }
    }

  def ejectLameFromEnterable(tourId: Tournament.ID, userId: User.ID): Funit =
    Sequencing(tourId)(tournamentRepo.enterableById) { tour =>
      kickOrRemove(tour, userId) >> {
        if (tour.isStarted) {
          if (tour.isArena)
            pairingRepo.findPlaying(tour.id, userId).map {
              _ foreach { currentPairing =>
                tellRound(currentPairing.gameId, AbortForce)
              }
            } >> pairingRepo.opponentsOf(tour.id, userId).flatMap { uids =>
              pairingRepo.forfeitByTourAndUserId(tour.id, userId) >>
                lila.common.Future.applySequentially(uids.toList)(updateArenaPlayer(tour, none))
            }
          else
            arrangementRepo.findPlaying(tour.id, userId) map { curArrangements =>
              curArrangements foreach { curArrangement =>
                curArrangement.gameId foreach {
                  tellRound(_, AbortForce)
                }
              }
            }
        } else updateNbPlayers(tour.id)
      } >>- {
        Bus.publish(
          lila.hub.actorApi.round.TourPlayerRemoved(tour.id, userId),
          "tourPlayerRemoved",
        )
        if (tour.hasArrangements) cached.arrangement.invalidatePlayers(tour.id)
        socket.foreach(_.reload(tour.id))
      }
    }

  def ejectLameFromHistory(tourId: Tournament.ID, userId: User.ID): Funit =
    Sequencing(tourId)(tournamentRepo.finishedById) { tour =>
      kickOrRemove(tour, userId) >> {
        tour.winnerId.contains(userId) ?? {
          playerRepo winner tour.id flatMap {
            _ ?? { p =>
              tournamentRepo.setWinnerId(tour.id, p.userId) >>- {
                callbacks.clearWinnersCache(tour)
                callbacks.clearTrophyCache(tour)
              }
            }
          }
        }
      } >> {
        callbacks.clearJsonViewCache(tour)
        callbacks.indexLeaderboard(tour).logFailure(logger, _ => s"${tour.id} indexLeaderboard")
      }
    }

  private def kickOrRemove(tour: Tournament, userId: User.ID) =
    if (tour.isCreated) playerRepo.remove(tour.id, userId)
    else playerRepo.kick(tour.id, userId)

  private val tournamentTopNb = 20
  private val tournamentTopCache = cacheApi[Tournament.ID, TournamentTop](16, "tournament.top") {
    _.refreshAfterWrite(3 second)
      .expireAfterAccess(5 minutes)
      .maximumSize(64)
      .buildAsyncFuture { id =>
        playerRepo.bestByTour(id, tournamentTopNb) dmap TournamentTop.apply
      }
  }

  def tournamentTop(tourId: Tournament.ID): Fu[TournamentTop] =
    tournamentTopCache get tourId

  object gameView {

    def player(pov: Pov): Fu[Option[GameView]] =
      (pov.game.tournamentId ?? get) flatMap {
        _ ?? { tour =>
          getTeamVs(tour, pov.game) zip getGameRanks(tour, pov.game) flatMap {
            case (teamVs, ranks) =>
              teamVs.fold(tournamentTop(tour.id) dmap some) { vs =>
                cached.teamInfo.get(tour.id -> vs.teams(pov.color)) map2 { info =>
                  TournamentTop(info.topPlayers take tournamentTopNb)
                }
              } dmap {
                GameView(tour, teamVs, ranks, _).some
              }
          }
        }
      }

    def watcher(game: Game): Fu[Option[GameView]] =
      (game.tournamentId ?? get) flatMap {
        _ ?? { tour =>
          getTeamVs(tour, game) zip getGameRanks(tour, game) dmap { case (teamVs, ranks) =>
            GameView(tour, teamVs, ranks, none).some
          }
        }
      }

    def mobile(game: Game): Fu[Option[GameView]] =
      (game.tournamentId ?? get) flatMap {
        _ ?? { tour =>
          getGameRanks(tour, game) dmap { ranks =>
            GameView(tour, none, ranks, none).some
          }
        }
      }

    def analysis(game: Game): Fu[Option[GameView]] =
      (game.tournamentId ?? get) flatMap {
        _ ?? { tour =>
          getTeamVs(tour, game) dmap { GameView(tour, _, none, none).some }
        }
      }

    def withTeamVs(game: Game): Fu[Option[TourAndTeamVs]] =
      (game.tournamentId ?? get) flatMap {
        _ ?? { tour =>
          getTeamVs(tour, game) dmap { TourAndTeamVs(tour, _).some }
        }
      }

    private def getGameRanks(tour: Tournament, game: Game): Fu[Option[GameRanks]] =
      ~ {
        game.sentePlayer.userId.ifTrue(tour.isStarted) flatMap { senteId =>
          game.gotePlayer.userId map { goteId =>
            cached ranking tour map { ranking =>
              import cats.implicits._
              (ranking.get(senteId), ranking.get(goteId)) mapN { (senteR, goteR) =>
                GameRanks(senteR + 1, goteR + 1)
              }
            }
          }
        }
      }

    private def getTeamVs(tour: Tournament, game: Game): Fu[Option[TeamBattle.TeamVs]] =
      tour.isTeamBattle ?? playerRepo.teamVs(tour.id, game)
  }

  def notableFinished = cached.notableFinishedCache.get {}

  def startedScheduled = tournamentRepo.startedScheduled(8)

  def playerInfo(tour: Tournament, userId: User.ID): Fu[Option[PlayerInfoExt]] =
    playerRepo.find(tour.id, userId) flatMap {
      _ ?? { player =>
        playerPovs(tour, userId, 50) zip {
          (!tour.isArena) ?? arrangementRepo.find(tour.id, userId).dmap { arrs =>
            val played = arrs.filter(_.hasGame)
            (played.size, played.count(_.winner contains userId)).some
          }
        } map { case (povs, totals) =>
          PlayerInfoExt(userId, player, povs, totals).some
        }
      }
    }

  def calendar: Fu[List[Tournament]] = {
    val from = DateTime.now.minusDays(1)
    tournamentRepo.calendar(from = from, to = from plusYears 1)
  }

  def resultStream(tour: Tournament, perSecond: MaxPerSecond, nb: Int): Source[Player.Result, _] =
    playerRepo
      .sortedCursor(tour.id, perSecond.value)
      .documentSource(nb)
      .throttle(perSecond.value, 1 second)
      .zipWithIndex
      .mapAsync(8) { case (player, index) =>
        lightUserApi.async(player.userId) map { lu =>
          Player.Result(player, lu | LightUser.fallback(player.userId), index.toInt + 1)
        }
      }

  def byOwnerStream(owner: User, perSecond: MaxPerSecond, nb: Int): Source[Tournament, _] =
    tournamentRepo
      .sortedCursor(owner, perSecond.value)
      .documentSource(nb)
      .throttle(perSecond.value, 1 second)

  def byOwnerPager(owner: User, page: Int): Fu[Paginator[Tournament]] =
    Paginator(
      adapter = tournamentRepo.byOwnerAdapter(owner),
      currentPage = page,
      maxPerPage = MaxPerPage(20),
    )

  object upcomingByPlayerPager {
    private val max = 20
    private val cache =
      cacheApi[User.ID, lila.db.paginator.StaticAdapter[Tournament]](
        32,
        "tournament.upcomingByPlayer",
      ) {
        _.expireAfterWrite(30 seconds)
          .buildAsyncFuture {
            tournamentRepo.upcomingAdapterExpensiveCacheMe(_, max)
          }
      }
    def apply(player: User, page: Int): Fu[Paginator[Tournament]] =
      cache.get(player.id) flatMap { adapter =>
        Paginator(
          adapter = adapter,
          currentPage = page,
          maxPerPage = MaxPerPage(max),
        )
      }
  }

  def arrangementsUpcoming(user: User, page: Int): Fu[Paginator[Arrangement]] =
    Paginator(
      adapter = arrangementRepo.upcomingAdapter(user),
      currentPage = page,
      maxPerPage = MaxPerPage(20),
    )

  def arrangemenstUpdated(user: User, page: Int): Fu[Paginator[Arrangement]] =
    Paginator(
      adapter = arrangementRepo.updatedAdapter(user),
      currentPage = page,
      maxPerPage = MaxPerPage(20),
    )

  def visibleByTeam(teamId: TeamID, nbPast: Int, nbNext: Int): Fu[Tournament.PastAndNext] =
    tournamentRepo.finishedByTeam(teamId, nbPast) zip
      tournamentRepo.upcomingByTeam(teamId, nbNext) map
      (Tournament.PastAndNext.apply _).tupled

  private def playerPovs(tour: Tournament, userId: User.ID, nb: Int): Fu[List[LightPov]] =
    (
      if (tour.isArena) pairingRepo.recentIdsByTourAndUserId(tour.id, userId, nb)
      else arrangementRepo.recentGameIdsByTourAndUserId(tour.id, userId, nb)
    ) flatMap
      gameRepo.light.gamesFromPrimary map {
        _ flatMap { LightPov.ofUserId(_, userId) }
      }

  private def Sequencing(
      tourId: Tournament.ID,
  )(fetch: Tournament.ID => Fu[Option[Tournament]])(run: Tournament => Funit): Funit =
    workQueue(tourId) {
      fetch(tourId) flatMap {
        _ ?? run
      }
    }

  private object updateTournamentStanding {

    import lila.hub.EarlyMultiThrottler

    // last published top hashCode
    private val lastPublished = lila.memo.CacheApi.scaffeineNoScheduler
      .initialCapacity(16)
      .expireAfterWrite(2 minute)
      .build[Tournament.ID, Int]()

    // read fresh: the cache would return the pre-game list and only reload in the background
    private def publishNow(tourId: Tournament.ID) = {
      val fresh = playerRepo.bestByTour(tourId, tournamentTopNb) dmap TournamentTop.apply
      tournamentTopCache.put(tourId, fresh)
      fresh map { top =>
        val lastHash: Int = ~lastPublished.getIfPresent(tourId)
        if (lastHash != top.hashCode) {
          Bus.publish(
            lila.hub.actorApi.round.TourStanding(tourId, JsonView.top(top, lightUserApi.sync)),
            "tourStanding",
          )
          lastPublished.put(tourId, top.hashCode)
        }
      }
    }

    private val throttler = system.actorOf(Props(new EarlyMultiThrottler(logger = logger)))

    def apply(tour: Tournament): Unit =
      if (!tour.isTeamBattle)
        throttler ! EarlyMultiThrottler.Work(
          id = tour.id,
          run = () => publishNow(tour.id),
          cooldown = 15.seconds,
        )
  }

  // work around circular dependency
  private var socket: Option[TournamentSocket]                = None
  private[tournament] def registerSocket(s: TournamentSocket) = { socket = s.some }
}

private object TournamentApi {

  case class Callbacks(
      clearJsonViewCache: Tournament => Unit,
      clearWinnersCache: Tournament => Unit,
      clearTrophyCache: Tournament => Unit,
      indexLeaderboard: Tournament => Funit,
  )
}
