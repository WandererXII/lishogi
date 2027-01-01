package lila.tournament

import scala.concurrent.ExecutionContext
import scala.concurrent.duration._

import play.api.i18n.Lang
import play.api.libs.json._

import org.joda.time.DateTime
import org.joda.time.format.ISODateTimeFormat

import shogi.format.forsyth.Sfen

import lila.common.Animal
import lila.common.Json._
import lila.common.LightUser
import lila.common.Uptime
import lila.game.Game
import lila.game.LightPov
import lila.hub.LightTeam.TeamID
import lila.memo.CacheApi._
import lila.rating.PerfType
import lila.socket.Socket.SocketVersion
import lila.user.LightUserApi
import lila.user.User

final class JsonView(
    lightUserApi: LightUserApi,
    playerRepo: PlayerRepo,
    pairingRepo: PairingRepo,
    tournamentRepo: TournamentRepo,
    cached: Cached,
    statsApi: TournamentStatsApi,
    shieldApi: TournamentShieldApi,
    cacheApi: lila.memo.CacheApi,
    proxyRepo: lila.round.GameProxyRepo,
    verify: Condition.Verify,
    duelStore: DuelStore,
    standingApi: TournamentStandingApi,
    pause: Pause,
)(implicit ec: ExecutionContext) {

  import JsonView._

  import lila.common.LightUser.lightUserWrites

  private case class CachableData(
      duels: JsArray,
      duelTeams: Option[JsObject],
      featured: Option[JsObject],
      podium: Option[JsArray],
  )

  def apply(
      tour: Tournament,
      page: Option[Int],
      me: Option[User],
      getUserTeamIds: User.ID => Fu[List[TeamID]],
      getTeamName: TeamID => Option[String],
      playerInfoExt: Option[PlayerInfoExt],
      socketVersion: Option[SocketVersion],
      partial: Boolean,
  )(implicit lang: Lang): Fu[JsObject] =
    for {
      data   <- cachableData get tour.id
      myInfo <- me ?? { fetchMyInfo(tour, _) }
      pauseDelay = me flatMap { u =>
        pause.remainingDelay(u.id, tour)
      }
      full = !partial
      stand <-
        (if (tour.isArena) (myInfo, page) match {
           case (_, Some(p)) => standingApi(tour, p)
           case (Some(i), _) => standingApi(tour, i.page)
           case _            => standingApi(tour, 1)
         }
         else cached.arrangement(tour.id))
      playerInfoJson <- playerInfoExt ?? { pie =>
        playerInfoExtended(tour, pie).map(_.some)
      }
      verdicts <- full ?? {
        me match {
          case None                        => fuccess(tour.conditions.accepted.some)
          case Some(_) if myInfo.isDefined => fuccess(tour.conditions.accepted.some)
          case Some(user) => verify(tour.conditions, user, tour.perfType, getUserTeamIds) map some
        }
      }
      isOrganizer = me.exists(u => tour.isOrganizer(u.id))
      candidates <-
        if (isOrganizer)
          lightUserApi.asyncManyFallback(tour.candidates).map(Some.apply)
        else fuccess(none)
      denied <-
        if (isOrganizer)
          lightUserApi.asyncManyFallback(tour.denied).map(Some.apply)
        else fuccess(none)
      stats       <- statsApi(tour)
      shieldOwner <- full.?? { shieldApi currentOwner tour }
      teamsToJoinWith <- full.??(~(for {
        u <- me; battle <- tour.teamBattle
      } yield getUserTeamIds(u.id) map { teams =>
        battle.teams.intersect(teams.toSet).toList
      }))
      teamStanding <- getTeamStanding(tour)
      myTeam       <- myInfo.flatMap(_.teamId) ?? { getMyRankedTeam(tour, _) }
      // larger arenas are paired without counting, like StartedArenaOrganizer
      nbActivePlayers <-
        (tour.isArena && tour.isStarted && myInfo.isDefined && tour.nbPlayers < 30) ?? playerRepo
          .nbActivePlayers(tour.id)
          .dmap(some)
      nbGames <- (tour.isArena && !tour.isCreated) ?? stats
        .fold(cached nbArenaGames tour.id)(s => fuccess(s.games))
        .dmap(some)
    } yield Json
      .obj(
        "nbPlayers" -> tour.nbPlayers,
        "duels"     -> data.duels,
        "standing"  -> stand,
      )
      .add("nbActivePlayers" -> nbActivePlayers)
      .add("nbGames" -> nbGames)
      .add("isStarted" -> tour.isStarted)
      .add("isFinished" -> tour.isFinished)
      .add("isRecentlyFinished" -> tour.isRecentlyFinished)
      .add("isClosed" -> tour.closed)
      .add("isFull" -> !tour.notFull)
      .add("candidatesOnly" -> tour.candidatesOnly)
      .add("candidates" -> candidates)
      .add("denied" -> denied)
      .add("isCandidate" -> me ?? (m => tour.candidates.contains(m.id)))
      .add("isDenied" -> me ?? (m => tour.denied.contains(m.id)))
      .add("candidatesFull" -> tour.candidatesFull)
      .add("secondsToFinish" -> (!tour.isFinished).option(tour.secondsToFinish))
      .add("secondsToStart" -> (!tour.isFinished).option(tour.secondsToStart))
      .add("me" -> myInfo.map(myInfoJson(me, pauseDelay)))
      .add("isBot" -> me.map(_.isBot))
      .add("featured" -> data.featured)
      .add("podium" -> data.podium)
      .add("playerInfo" -> playerInfoJson)
      .add("pairingsClosed" -> tour.pairingsClosed)
      .add("stats" -> stats)
      .add("socketVersion" -> socketVersion.map(_.value))
      .add("teamStanding" -> teamStanding)
      .add("myTeam" -> myTeam)
      .add("duelTeams" -> data.duelTeams) ++
      full.?? {
        Json
          .obj(
            "id"        -> tour.id,
            "createdBy" -> tour.createdBy,
            "startsAt"  -> formatDate(tour.startsAt),
            "system"    -> tour.format.key,
            "fullName"  -> tour.trans,
            "minutes"   -> tour.minutes,
            "perf"      -> tour.perfType,
            "clock"     -> tour.timeControl,
            "variant"   -> tour.variant.key,
            "rated"     -> tour.isRated,
          )
          .add("coOrganizers" -> tour.coOrganizers.some.filter(_.nonEmpty))
          .add("maxGames" -> tour.isOrganized.option(lila.tournament.Format.Organized.maxGames))
          .add("spotlight" -> tour.spotlight)
          .add("berserkable" -> tour.berserkable)
          .add("proMode" -> tour.proMode)
          .add(
            "position" -> tour.position.ifTrue(full).map(sfen => positionJson(sfen)),
          )
          .add(
            "verdicts" -> verdicts.map(Condition.JSONHandlers.verdictsFor(_, tour.perfType, lang)),
          )
          .add("schedule" -> tour.schedule.map(scheduleJson))
          .add("private" -> tour.isPrivate)
          .add("proverb" -> (!tour.isFinished).option(lila.common.Proverb.one(tour.id)))
          .add("defender" -> shieldOwner.map(_.value))
          .add("animal" -> Animal.wikiUrl(tour.name).map { url =>
            Json.obj("name" -> tour.name, "url" -> url)
          })
          .add("teamBattle" -> tour.teamBattle.map { battle =>
            Json
              .obj(
                "teams" -> JsObject(battle.sortedTeamIds.map { id =>
                  id -> JsString(getTeamName(id).getOrElse(id))
                }),
                "nbLeaders" -> battle.nbLeaders,
              )
              .add("joinWith" -> me.isDefined.option(teamsToJoinWith.sorted))
          })
          .add("description" -> tour.description)
          .add("icon" -> tour.icon)
      }

  def clearCache(tour: Tournament): Unit = {
    standingApi clearCache tour
    cachableData invalidate tour.id
    cached.arrangement invalidatePlayers tour.id
    cached.arrangement invalidateArrangements tour.id
    cached invalidateFinishedRanking tour.id
    podiumJsonCache invalidate tour.id
  }

  def fetchMyInfo(tour: Tournament, me: User): Fu[Option[MyInfo]] =
    playerRepo.find(tour.id, me.id) flatMap {
      _ ?? { player =>
        fetchCurrentGameId(tour, me) flatMap { gameId =>
          getOrGuessRank(tour, player) dmap { rank =>
            MyInfo(rank + 1, player.withdraw, gameId, player.team).some
          }
        }
      }
    }

  // if the user is not yet in the cached ranking,
  // guess its rank based on other players scores in the DB
  private def getOrGuessRank(tour: Tournament, player: Player): Fu[Int] =
    cached ranking tour flatMap {
      _ get player.userId match {
        case Some(rank) => fuccess(rank)
        case None       => playerRepo.computeRankOf(player)
      }
    }

  def playerInfoExtended(tour: Tournament, info: PlayerInfoExt): Fu[JsObject] =
    if (tour.isArena)
      playerInfoExtendedArena(tour, info)
    else playerInfoExtendedArrangements(tour, info)

  private def playerInfoExtendedArena(tour: Tournament, info: PlayerInfoExt): Fu[JsObject] =
    for {
      ranking <- cached ranking tour
      sheet   <- cached.sheet(tour, info.userId)
      user    <- lightUserApi.asyncFallback(info.userId)
    } yield info match {
      case PlayerInfoExt(_, player, povs, _) =>
        val isPlaying = povs.headOption.??(_.game.playable)
        val povScores: List[(LightPov, Option[arena.Sheet.Score])] = povs zip {
          (isPlaying ?? List(none[arena.Sheet.Score])) ::: sheet.scores.map(some)
        }
        Json.obj(
          "player" -> Json
            .obj(
              "id"     -> user.id,
              "name"   -> user.name,
              "rating" -> player.rating,
              "score"  -> player.scoreNotKicked,
              "fire"   -> player.fire,
              "nb"     -> sheetNbs(sheet),
            )
            .add("title" -> user.title)
            .add("countryCode" -> user.countryCode)
            .add("performance" -> player.performanceOption)
            .add("rank" -> ranking.get(user.id).map(1 +))
            .add("provisional" -> player.provisional)
            .add("withdraw" -> player.withdraw)
            .add("kicked" -> player.kicked)
            .add("team" -> player.team),
          "pairings" -> povScores.map { case (pov, score) =>
            Json
              .obj(
                "id"     -> pov.gameId,
                "color"  -> pov.color.name,
                "op"     -> gameUserJson(pov.opponent),
                "win"    -> score.flatMap(_.isWin),
                "status" -> pov.game.status.id,
                "score"  -> score.map(sheetScoreJson),
              )
              .add("berserk" -> pov.player.berserk)
          },
        )
    }

  private def playerInfoExtendedArrangements(tour: Tournament, info: PlayerInfoExt): Fu[JsObject] =
    for {
      ranking <- cached ranking tour
      user    <- lightUserApi.asyncFallback(info.userId)
    } yield info match {
      case PlayerInfoExt(_, player, povs, totals) =>
        val (nbGame, nbWin) = totals | (
          povs.size -> povs.count(_.game.winner.exists(_.userId.contains(user.id)))
        )
        Json.obj(
          "player" -> Json
            .obj(
              "id"     -> user.id,
              "name"   -> user.name,
              "rating" -> player.rating,
              "score"  -> player.scoreNotKicked,
              "fire"   -> player.fire,
              "nb" -> Json.obj(
                "game" -> nbGame,
                "win"  -> nbWin,
              ),
            )
            .add("title" -> user.title)
            .add("countryCode" -> user.countryCode)
            .add("performance" -> player.performanceOption)
            .add("rank" -> ranking.get(user.id).map(1 +))
            .add("provisional" -> player.provisional)
            .add("withdraw" -> player.withdraw)
            .add("kicked" -> player.kicked)
            .add("team" -> player.team),
          "arrangements" -> povs.map { pov =>
            Json
              .obj(
                "id"     -> pov.gameId,
                "color"  -> pov.color.name,
                "op"     -> gameUserJson(pov.opponent),
                "win"    -> pov.win,
                "status" -> pov.game.status.id,
                // get score from arrangs
              )

          },
        )
    }

  private def fetchCurrentGameId(tour: Tournament, user: User): Fu[Option[Game.ID]] =
    if (tour.hasArrangements) fuccess(none) // we can get that from arrangs
    else if (Uptime.startedSinceSeconds(60)) fuccess(duelStore.find(tour, user))
    else pairingRepo.playingByTourAndUserId(tour.id, user.id)

  private def fetchFeaturedGame(tour: Tournament): Fu[Option[FeaturedGame]] =
    tour.featuredId.ifTrue(tour.isStarted) ?? proxyRepo.game flatMap {
      _ ?? { game =>
        cached ranking tour flatMap { ranking =>
          (game.twoUserIds ?? { uids =>
            playerRepo.pairByTourAndUserIds(tour.id, uids._1, uids._2)
          }) map { pairOption =>
            for {
              (p1, p2) <- pairOption
              rp1      <- RankedPlayer(ranking)(p1)
              rp2      <- RankedPlayer(ranking)(p2)
            } yield FeaturedGame(game, rp1, rp2)
          }
        }
      }
    }

  private def sheetNbs(s: arena.Sheet) =
    Json.obj(
      "game"    -> s.scores.size,
      "berserk" -> s.scores.count(_.isBerserk),
      "win"     -> s.scores.count(_.res == arena.Sheet.ResWin),
    )

  private val cachableData = cacheApi[Tournament.ID, CachableData](16, "tournament.json.cachable") {
    _.expireAfterWrite(1 second)
      .buildAsyncFuture { id =>
        for {
          tour <- tournamentRepo byId id
          duels = duelStore.bestRated(id, 6)
          jsonDuels <- duels.map(duelJson).sequenceFu
          duelTeams <- tour.exists(_.isTeamBattle) ?? {
            playerRepo.teamsOfPlayers(
              id,
              duels.foldLeft(List.empty[User.ID])(_ ::: _.userIds),
            ) map { teams =>
              JsObject(teams map { case (userId, teamId) =>
                (userId, JsString(teamId))
              }).some
            }
          }
          featured <- tour ?? fetchFeaturedGame
          podium   <- tour.exists(t => t.isFinished && t.isArena) ?? podiumJsonCache.get(id)
        } yield CachableData(
          duels = JsArray(jsonDuels),
          duelTeams = duelTeams,
          featured = featured map featuredJson,
          podium = podium,
        )
      }
  }

  private def featuredJson(featured: FeaturedGame) = {
    val game = featured.game
    def ofPlayer(rp: RankedPlayer, p: lila.game.Player) = {
      val light = lightUserApi sync rp.player.userId
      Json
        .obj(
          "rank"   -> rp.rank,
          "name"   -> light.fold(rp.player.userId)(_.name),
          "rating" -> rp.player.rating,
        )
        .add("title" -> light.flatMap(_.title))
        .add("countryCode" -> light.flatMap(_.countryCode))
        .add("provisional" -> rp.player.provisional)
        .add("berserk" -> p.berserk)
    }
    Json.obj(
      "id"       -> game.id,
      "sfen"     -> game.position.toSfenWithoutMoveNumber,
      "color"    -> game.firstColor.name,
      "lastMove" -> ~game.lastUsiStr,
      "variant"  -> game.variant.key,
      "sente"    -> ofPlayer(featured.sente, game player shogi.Sente),
      "gote"     -> ofPlayer(featured.gote, game player shogi.Gote),
    )
  }

  private def myInfoJson(u: Option[User], delay: Option[Pause.Delay])(i: MyInfo) =
    Json
      .obj(
        "rank"     -> i.rank,
        "withdraw" -> i.withdraw,
        "gameId"   -> i.gameId,
        "username" -> u.map(_.username),
      )
      .add("pauseDelay", delay.map(_.seconds))

  private def gameUserJson(player: lila.game.Player): JsObject = {
    val light = player.userId flatMap lightUserApi.sync
    Json
      .obj("rating" -> player.rating)
      .add("id" -> player.userId)
      .add("name" -> light.map(_.name))
      .add("title" -> light.flatMap(_.title))
      .add("countryCode" -> light.flatMap(_.countryCode))
      .add("provisional" -> player.provisional)
  }

  private val podiumJsonCache =
    cacheApi[Tournament.ID, Option[JsArray]](32, "tournament.podiumJson") {
      _.expireAfterAccess(10 seconds)
        .maximumSize(256)
        .buildAsyncFuture { id =>
          tournamentRepo finishedById id flatMap {
            _ ?? { tour =>
              playerRepo.bestByTourWithRank(id, 3).map(_.filterNot(_.player.kicked)).flatMap {
                top3 =>
                  // check that the winner is still correctly denormalized
                  top3.headOption
                    .map(_.player.userId)
                    .filter(w => tour.winnerId.fold(true)(w !=)) foreach {
                    tournamentRepo.setWinnerId(tour.id, _)
                  }
                  top3.map { case rp @ RankedPlayer(_, player) =>
                    for {
                      sheet <- cached.sheet(tour, player.userId)
                      json  <- arenaPlayerJson(lightUserApi, sheet.some, rp, tour.streakable)
                    } yield json ++ Json
                      .obj(
                        "nb" -> sheetNbs(sheet),
                      )
                      .add("performance" -> player.performanceOption)
                  }.sequenceFu
              } map { l =>
                JsArray(l).some
              }
            }
          }
        }
    }

  private def duelPlayerJson(p: Duel.DuelPlayer): Fu[JsObject] =
    lightUserApi.async(p.name.id) map { u =>
      Json
        .obj(
          "n" -> u.fold(p.name.value)(_.name),
          "r" -> p.rating.value,
          "k" -> p.rank.value,
        )
        .add("t" -> u.flatMap(_.title))
        .add("cc" -> u.flatMap(_.countryCode))
    }

  private def duelJson(d: Duel): Fu[JsObject] =
    for {
      u1 <- duelPlayerJson(d.p1)
      u2 <- duelPlayerJson(d.p2)
    } yield Json.obj(
      "id" -> d.gameId,
      "p"  -> Json.arr(u1, u2),
    )

  def getTeamStanding(tour: Tournament): Fu[Option[JsArray]] =
    tour.isTeamBattle ?? { teamStandingJsonCache get tour.id dmap some }

  def apiTeamStanding(tour: Tournament): Fu[Option[JsArray]] =
    tour.teamBattle ?? { battle =>
      if (battle.hasTooManyTeams) bigTeamStandingJsonCache get tour.id dmap some
      else teamStandingJsonCache get tour.id dmap some
    }

  private val teamStandingJsonCache =
    cacheApi[Tournament.ID, JsArray](4, "tournament.teamStanding") {
      _.expireAfterWrite(1 second)
        .buildAsyncFuture(fetchAndRenderTeamStandingJson(TeamBattle.displayTeams))
    }

  private val bigTeamStandingJsonCache =
    cacheApi[Tournament.ID, JsArray](4, "tournament.teamStanding.big") {
      _.expireAfterWrite(2 seconds)
        .buildAsyncFuture(fetchAndRenderTeamStandingJson(TeamBattle.maxTeams))
    }

  private def fetchAndRenderTeamStandingJson(max: Int)(id: Tournament.ID) =
    cached.battle.teamStanding.get(id) map { ranked =>
      JsArray(ranked take max map teamBattleRankedWrites.writes)
    }

  implicit private val teamBattleRankedWrites: Writes[TeamBattle.RankedTeam] = OWrites { rt =>
    Json.obj(
      "rank"  -> rt.rank,
      "id"    -> rt.teamId,
      "score" -> rt.score,
      "players" -> rt.leaders.map { p =>
        Json
          .obj(
            "user"   -> lightUserApi.sync(p.userId),
            "rating" -> p.rating,
            "score"  -> p.score,
          )
          .add("provisional" -> p.provisional)
      },
    )
  }

  private def getMyRankedTeam(tour: Tournament, teamId: TeamID): Fu[Option[TeamBattle.RankedTeam]] =
    tour.teamBattle.exists(_.hasTooManyTeams) ??
      cached.battle.teamStanding.get(tour.id) map {
        _.find(_.teamId == teamId)
      }

  private val teamInfoCache =
    cacheApi[(Tournament.ID, TeamID), Option[JsObject]](16, "tournament.teamInfo.json") {
      _.expireAfterWrite(5 seconds)
        .maximumSize(32)
        .buildAsyncFuture { case (tourId, teamId) =>
          cached.teamInfo.get(tourId -> teamId) flatMap {
            _ ?? { info =>
              lightUserApi.preloadMany(info.topPlayers.map(_.userId)) inject Json
                .obj(
                  "id"        -> teamId,
                  "nbPlayers" -> info.nbPlayers,
                  "rating"    -> info.avgRating,
                  "perf"      -> info.avgPerf,
                  "score"     -> info.avgScore,
                  "topPlayers" -> info.topPlayers.flatMap { p =>
                    lightUserApi.sync(p.userId) map { user =>
                      Json
                        .obj(
                          "name"   -> user.name,
                          "rating" -> p.rating,
                          "score"  -> p.score,
                        )
                        .add("fire" -> p.fire)
                        .add("title" -> user.title)
                        .add("countryCode" -> user.countryCode)
                        .add("provisional" -> p.provisional)
                    }
                  },
                )
                .some
            }
          }
        }
    }

  def teamInfo(tour: Tournament, teamId: TeamID): Fu[Option[JsObject]] =
    tour.isTeamBattle ?? {
      teamInfoCache get (tour.id -> teamId)
    }
}

object JsonView {

  def top(t: TournamentTop, getLightUser: LightUser.GetterSync): JsArray =
    JsArray {
      t.value.map { p =>
        val light = getLightUser(p.userId)
        Json
          .obj(
            "n" -> light.fold(p.userId)(_.name),
            "s" -> p.scoreNotKicked,
          )
          .add("t" -> light.flatMap(_.title))
          .add("f" -> p.fire)
          .add("w" -> p.withdraw)
      }
    }

  val playerResultWrites: OWrites[Player.Result] = OWrites[Player.Result] {
    case Player.Result(player, user, rank) =>
      Json
        .obj(
          "rank"     -> rank,
          "score"    -> player.scoreNotKicked,
          "rating"   -> player.rating,
          "username" -> user.name,
        )
        .add("title" -> user.title)
        .add("performance" -> player.performanceOption)
        .add("team" -> player.team)
  }

  def arenaPlayerJson(
      lightUserApi: LightUserApi,
      sheets: Map[String, arena.Sheet],
      streakable: Boolean,
  )(rankedPlayer: RankedPlayer)(implicit ec: ExecutionContext): Fu[JsObject] =
    arenaPlayerJson(lightUserApi, sheets get rankedPlayer.player.userId, rankedPlayer, streakable)

  private[tournament] def arenaPlayerJson(
      lightUserApi: LightUserApi,
      sheet: Option[arena.Sheet],
      rankedPlayer: RankedPlayer,
      streakable: Boolean,
  )(implicit ec: ExecutionContext): Fu[JsObject] = {
    val p = rankedPlayer.player
    lightUserApi async p.userId map { light =>
      Json
        .obj(
          "id"     -> p.userId,
          "name"   -> light.fold(p.userId)(_.name),
          "rank"   -> rankedPlayer.rank,
          "rating" -> p.rating,
          "score"  -> p.scoreNotKicked,
          "sheet"  -> sheet.map(sheetJson(streakable)),
        )
        .add("title" -> light.flatMap(_.title))
        .add("countryCode" -> light.flatMap(_.countryCode))
        .add("provisional" -> p.provisional)
        .add("withdraw" -> p.withdraw)
        .add("kicked" -> p.kicked)
        .add("team" -> p.team)
    }
  }

  private[tournament] def sheetJson(streakable: Boolean)(s: arena.Sheet) =
    Json
      .obj(
        "scores" -> s.scores.reverse.map(sheetScoreJson),
        "total"  -> s.total,
      )
      .add("fire" -> (streakable && s.onFire))

  private[tournament] def sheetScoreJson(score: arena.Sheet.Score) =
    if (score.flag == arena.Sheet.Normal) JsNumber(score.value)
    else Json.arr(score.value, score.flag.id)

  private[tournament] def arrangementPlayerJson(
      lightUserApi: LightUserApi,
      player: Player,
  )(implicit ec: ExecutionContext): Fu[JsObject] =
    lightUserApi asyncFallback player.userId map { light =>
      Json
        .obj(
          "id"         -> player.userId,
          "name"       -> light.name,
          "patron"     -> light.isPatron,
          "order"      -> ~player.order,
          "rating"     -> player.rating,
          "score"      -> player.scoreNotKicked,
          "magicScore" -> player.magicScore,
        )
        .add("title" -> light.title)
        .add("countryCode" -> light.countryCode)
        .add("provisional" -> player.provisional)
        .add("kicked" -> player.kicked)
        .add("withdraw" -> player.withdraw)
    }

  private[tournament] def arrangement(a: Arrangement): JsObject =
    Json
      .obj(
        "id" -> a.id,
      )
      .add("user1", a.user1 map arrangementUser)
      .add("user2", a.user2 map arrangementUser)
      .add("name", a.name)
      .add("color", a.color.map(_.name))
      .add("points", a.points.map(arrangementPoints))
      .add("gameId", a.gameId)
      .add("prevGameIds", a.prevGameIds.nonEmpty option a.prevGameIds)
      .add("startedAt", a.startedAt)
      .add("status", a.status.map(_.id))
      .add("winner", a.winner)
      .add("plies", a.plies)
      .add("scheduledAt", a.scheduledAt)
      .add("locked", a.lockedScheduledAt)

  def arrangementWithTour(
      a: Arrangement,
      tourName: String,
      lightUser: User.ID => LightUser,
  ): JsObject = {
    def withLight(u: Arrangement.User) =
      LightUser.lightUserWrites.writes(lightUser(u.id)) ++ arrangementUser(u)
    (arrangement(a) + ("tour" -> Json.obj("id" -> a.tourId, "name" -> tourName)))
      .add("user1", a.user1 map withLight)
      .add("user2", a.user2 map withLight)
  }

  private def arrangementUser(u: Arrangement.User): JsObject =
    Json
      .obj(
        "id" -> u.id,
      )
      .add("scheduledAt", u.scheduledAt)

  private def formatDate(date: DateTime) = ISODateTimeFormat.dateTime print date

  private def arrangementPoints(pts: Arrangement.Points): JsObject =
    Json
      .obj(
        "w" -> pts.win,
        "d" -> pts.draw,
        "l" -> pts.loss,
      )

  private[tournament] def scheduleJson(s: Schedule) =
    Json.obj(
      "freq"  -> s.freq.key,
      "speed" -> s.speed.key,
    )

  implicit val clockWrites: OWrites[TimeControl] = OWrites {
    case TimeControl.RealTime(c) =>
      Json.obj(
        "limit"     -> c.limitSeconds,
        "byoyomi"   -> c.byoyomiSeconds,
        "increment" -> c.incrementSeconds,
        "periods"   -> c.periodsTotal,
      )
    case TimeControl.Correspondence(d) =>
      Json.obj(
        "days" -> d,
      )
  }

  private[tournament] def positionJson(sfen: Sfen)(implicit lang: Lang): JsObject =
    Json
      .obj(
        "name" -> lila.i18n.I18nKeys.fromPosition.txt(),
        "sfen" -> sfen,
      )

  implicit val lightUserSeqWrites: Writes[Seq[lila.common.LightUser]] =
    Writes.seq[lila.common.LightUser]

  implicit private[tournament] val spotlightWrites: OWrites[Spotlight] = OWrites { s =>
    Json
      .obj(
        "headline"    -> s.headline,
        "description" -> s.description,
      )
  }

  implicit private[tournament] def perfTypeWrites(implicit lang: Lang): OWrites[PerfType] =
    OWrites { pt =>
      Json.obj(
        "key"  -> pt.key,
        "icon" -> pt.icon,
        "name" -> pt.trans,
      )
    }

  implicit private[tournament] val statsWrites: Writes[TournamentStats] =
    Json.writes[TournamentStats]
}
