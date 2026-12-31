package controllers

import scala.concurrent.duration._
import scala.language.existentials
import scala.util.chaining._

import play.api.data.Form
import play.api.http.ContentTypes
import play.api.libs.EventSource
import play.api.libs.json._
import play.api.mvc._
import views._

import akka.stream.scaladsl._
import scalatags.Text.Frag

import lila.api.BodyContext
import lila.api.Context
import lila.app._
import lila.app.mashup.GameFilter
import lila.app.mashup.GameFilterMenu
import lila.common.HTTPRequest
import lila.common.IpAddress
import lila.common.paginator.Paginator
import lila.game.Pov
import lila.game.{ Game => GameModel }
import lila.i18n.{ I18nKeys => trans }
import lila.rating.PerfType
import lila.socket.Socket.SocketVersion
import lila.socket.UserLagCache
import lila.user.{ User => UserModel }

final class User(
    env: Env,
    roundC: => Round,
    gameC: => Game,
    modC: => Mod,
    searchC: => Search,
) extends LilaController(env) {

  private def relationApi    = env.relation.api
  private def userGameSearch = env.gameSearch.userGameSearch

  def tv(username: String) =
    Open { implicit ctx =>
      OptionFuResult(env.user.repo named username) { user =>
        currentlyPlaying(user) orElse lastPlayed(user) flatMap {
          _.fold(fuccess(Redirect(routes.User.show(username)))) { case (pov, version) =>
            roundC.renderWatcher(pov, version, userTv = user.some)
          }
        }
      }
    }

  def tvExport(username: String) =
    Action.async { req =>
      val userId = UserModel normalize username
      env.game.cached.lastPlayedPlayingId(userId) orElse
        env.game.gameRepo.quickLastPlayedId(userId) flatMap {
          case None         => NotFound("No ongoing game").fuccess
          case Some(gameId) => gameC.exportGame(gameId, req)
        }
    }

  private def apiGames(u: UserModel, filter: String, page: Int)(implicit ctx: BodyContext[_]) = {
    userGames(u, filter, page) flatMap env.api.userGameApi.jsPaginator map { res =>
      Ok(res ++ Json.obj("filter" -> GameFilterMenu.currentOf(GameFilterMenu.all, filter).name))
    }
  }

  def show(username: String) =
    OpenBody { implicit ctx =>
      EnabledUser(username) { u =>
        negotiate(
          html = renderShow(u),
          json = apiGames(u, GameFilter.All.name, 1),
        )
      }
    }
  private def renderShow(
      u: UserModel,
      status: Results.Status = Results.Ok,
      rejectedNote: Option[Form[_]] = none,
  )(implicit ctx: Context) =
    if (HTTPRequest.isSynchronousHttp(ctx.req)) {
      for {
        as     <- env.activity.read.recent(u)
        nbs    <- env.userNbGames(u, ctx, withCrosstable = false)
        info   <- env.userInfo(u, nbs, ctx)
        social <- env.socialInfo(u, ctx)
      } yield status {
        lila.mon.chronoSync(_.user segment "renderSync") {
          html.user.show.page.activity(u, as, info, social, rejectedNote)
        }
      }
    } else
      env.activity.read.recent(u) map { as =>
        status(html.activity(u, as))
      }

  def gamesAll(username: String, page: Int) = games(username, GameFilter.All.name, page)

  // the search tab searches like /games/search
  private def LimitSearch(filter: String, page: Int)(res: => Fu[Result])(implicit ctx: Context) =
    if (filter == GameFilter.Search.name)
      searchC.limitGameSearch(page) {
        negotiate(
          html = rateLimited(trans.search.oneSearchAtATime.txt()).fuccess,
          json = searchC.concurrentSearchJson,
        )
      }(res)
    else res

  def games(username: String, filter: String, page: Int) =
    OpenBody { implicit ctx =>
      Reasonable(page) {
        EnabledUser(username) { u =>
          LimitSearch(filter, page)(
            negotiate(
              html = for {
                nbs <- env.userNbGames(u, ctx, withCrosstable = true)
                filters = GameFilterMenu(u, nbs, filter)
                pag <- env
                  .gamePaginator(
                    user = u,
                    nbs = nbs.some,
                    filter = filters.current,
                    me = ctx.me,
                    page = page,
                  )(ctx.body, formBinding)
                  .dmap(reasonablePages(_))
                _ <- env.user.lightUserApi preloadMany pag.currentPageResults.flatMap(_.userIds)
                _ <- env.tournament.cached.nameCache preloadMany {
                  pag.currentPageResults.flatMap(_.tournamentId).map(_ -> ctxLang)
                }
                res <-
                  if (HTTPRequest isSynchronousHttp ctx.req) for {
                    info   <- env.userInfo(u, nbs, ctx)
                    _      <- env.team.cached.nameCache preloadMany info.teamIds
                    social <- env.socialInfo(u, ctx)
                    searchForm =
                      (filters.current == GameFilter.Search) option
                        GameFilterMenu
                          .searchForm(userGameSearch, filters.current)(ctx.body, formBinding)
                  } yield html.user.show.page.games(u, info, pag, filters, searchForm, social)
                  else fuccess(html.user.show.gamesContent(u, nbs, pag, filters, filter))
              } yield res,
              json = apiGames(u, filter, page),
            ),
          )
        }
      }
    }

  private def EnabledUser(
      username: String,
  )(f: UserModel => Fu[Result])(implicit ctx: Context): Fu[Result] =
    env.user.repo named username flatMap {
      case None if isGranted(_.UserSpy)                 => modC.searchTerm(username.trim)
      case None                                         => notFound
      case Some(u) if u.enabled || isGranted(_.UserSpy) => f(u)
      case Some(u) =>
        negotiate(
          html = env.user.repo isErased u flatMap { erased =>
            if (erased.value) notFound
            else NotFound(html.user.show.page.disabled(u)).fuccess
          },
          json = fuccess(NotFound(jsonError("No such user, or account closed"))),
        )
    }

  def showMini(username: String) =
    Open { implicit ctx =>
      OptionFuResult(env.user.repo named username) { user =>
        if (user.enabled || isGranted(_.UserSpy))
          ctx.userId.?? { relationApi.fetchBlocks(user.id, _) } zip
            ctx.userId.?? { env.game.crosstableApi.fetchOrEmpty(user.id, _) dmap some } zip
            ctx.isAuth.?? { env.pref.api.followable(user.id) } zip
            ctx.userId.?? { relationApi.fetchRelation(_, user.id) } flatMap {
              case (((blocked, crosstable), followable), relation) =>
                val ping = env.socket.isOnline(user.id) ?? UserLagCache.getLagRating(user.id)
                negotiate(
                  html = !ctx.is(user) ?? currentlyPlaying(user) map { pv =>
                    Ok(
                      html.user
                        .mini(user, pv.map(_._1), blocked, followable, relation, ping, crosstable),
                    )
                      .withHeaders(CACHE_CONTROL -> "max-age=5")
                  },
                  json = {
                    import lila.game.JsonView.crosstableWrites
                    fuccess(
                      Ok(
                        Json.obj(
                          "crosstable" -> crosstable,
                          "perfs"      -> lila.user.JsonView.perfs(user, user.best8Perfs),
                        ),
                      ),
                    )
                  },
                )
            }
        else fuccess(Ok(html.user.bits.miniClosed(user)))
      }
    }

  def online =
    Action.async { implicit req =>
      val max = 50
      negotiate(
        html = notFoundJson(),
        json = env.user.cached.getTop50Online map { users =>
          Ok(
            Json.toJson(
              users
                .take(getInt("nb", req).fold(10)(_ min max))
                .map(env.user.jsonView(_)),
            ),
          )
        },
      )
    }

  def ratingHistory(username: String) =
    OpenBody { implicit ctx =>
      EnabledUser(username) { u =>
        env.history
          .ratingChartApi(u)
          .dmap(_ | "[]") // send an empty JSON array if no history JSON is available
          .dmap { Ok(_) as JSON }
      }
    }

  private def currentlyPlaying(user: UserModel): Fu[Option[(Pov, SocketVersion)]] =
    env.game.cached.lastPlayedPlayingId(user.id) flatMap {
      _ ?? { env.round.proxyRepo.povWithVersion(_, user) }
    }

  private def lastPlayed(user: UserModel): Fu[Option[(Pov, SocketVersion)]] =
    env.game.gameRepo
      .quickLastPlayedId(user.id)
      .flatMap(_ ?? { gid =>
        env.round.proxyRepo.povWithVersion(gid, user)
      })

  private val UserGamesRateLimitPerIP = new lila.memo.RateLimit[IpAddress](
    credits = 500,
    duration = 10.minutes,
    key = "user_games.web.ip",
  )

  private def userGames(
      u: UserModel,
      filterName: String,
      page: Int,
  )(implicit ctx: BodyContext[_]): Fu[Paginator[GameModel]] = {
    UserGamesRateLimitPerIP(
      HTTPRequest lastRemoteAddress ctx.req,
      cost = page,
      msg = s"on ${u.username}",
    ) {
      lila.mon.http.userGamesCost.increment(page.toLong)
      for {
        pagFromDb <- env
          .gamePaginator(
            user = u,
            nbs = none,
            filter = GameFilterMenu.currentOf(GameFilterMenu.all, filterName),
            me = ctx.me,
            page = page,
          )(ctx.body, formBinding)
          .dmap(reasonablePages(_))
        pag <- pagFromDb.mapFutureResults(env.round.proxyRepo.upgradeIfPresent)
        _ <- env.tournament.cached.nameCache preloadMany {
          pag.currentPageResults.flatMap(_.tournamentId).map(_ -> ctxLang)
        }
        _ <- env.user.lightUserApi preloadMany pag.currentPageResults.flatMap(_.userIds)
      } yield pag
    }(fuccess(Paginator.empty[GameModel]))
  }

  def list =
    Open { implicit ctx =>
      env.user.cached.top10.get {} flatMap { leaderboards =>
        negotiate(
          html =
            for {
              nbAllTime      <- env.user.cached.top10NbGame.get {}
              tourneyWinners <- env.tournament.winners.all.map(_.top)
              topOnline      <- env.user.cached.getTop50Online
              _              <- env.user.lightUserApi preloadMany tourneyWinners.map(_.userId)
            } yield Ok(
              html.user.list(
                tourneyWinners = tourneyWinners,
                online = topOnline,
                leaderboards = leaderboards,
                nbAllTime = nbAllTime,
              ),
            ),
          json = fuccess {
            implicit val lpWrites =
              OWrites[UserModel.LightPerf](env.user.jsonView.lightPerfIsOnline)
            Ok(
              Json.obj(
                "realTime"       -> leaderboards.realTime,
                "correspondence" -> leaderboards.correspondence,
                "minishogi"      -> leaderboards.minishogi,
                "chushogi"       -> leaderboards.chushogi,
                "annanshogi"     -> leaderboards.annanshogi,
                "kyotoshogi"     -> leaderboards.kyotoshogi,
                "checkshogi"     -> leaderboards.checkshogi,
                "dobutsu"        -> leaderboards.dobutsu,
              ),
            )
          },
        )
      }
    }

  def topNb(nb: Int, perfKey: String) =
    Open { implicit ctx =>
      PerfType.byKey(perfKey) ?? { perfType =>
        val limit = nb atLeast 1 atMost 200
        env.user.cached.top200Perf get perfType.id dmap {
          _ take limit
        } flatMap { users =>
          negotiate(
            html = Ok(html.user.top(perfType, limit, users)).fuccess,
            json = fuccess {
              implicit val lpWrites =
                OWrites[UserModel.LightPerf](env.user.jsonView.lightPerfIsOnline)
              Ok(Json.obj("users" -> users))
            },
          )
        }
      }
    }

  def topMonth =
    Open { implicit ctx =>
      negotiate(
        html = notFound,
        json = env.user.cached.topMonth.map { users =>
          Ok(Json toJson users.map(env.user.jsonView.lightPerfIsOnline))
        },
      )
    }

  def mod(username: String) =
    Secure(_.UserSpy) { implicit ctx => _ =>
      if (HTTPRequest isEventSource ctx.req) renderModZone(username)
      else fuccess(modC.redirect(username))
    }

  private def modZoneSegment(fu: Fu[Frag], name: String, user: UserModel): Source[Frag, _] =
    Source futureSource {
      fu.monSuccess(_.mod zoneSegment name)
        .logFailure(lila.log("modZoneSegment").branch(s"$name ${user.id}"))
        .map(Source.single)
    }

  private def renderModZone(username: String)(implicit ctx: Context): Fu[Result] = {
    env.user.repo withEmails username orFail s"No such user $username" map {
      case UserModel.WithEmails(user, emails) =>
        import html.user.{ mod => view }
        import lila.app.ui.ScalatagsExtensions.LilaFragZero

        val nbOthers = getInt("nbOthers") | 100

        val plan = env.plan.api.recentChargesOf(user).map(view.plan).dmap(~_)

        val prefs = env.pref.api.getPref(user) map view.prefs(user)

        val rageSit = env.playban.api.getRageSit(user.id).map(view.showRageSit)

        val actions = env.user.repo.isErased(user) map { erased =>
          html.user.mod.actions(user, emails, erased)
        }
        val showIpPrint =
          isGranted(_.ViewIpPrint) || (user.lameOrAlt && !user.hasTitle)
        val spyFu = env.security.userSpy(user, nbOthers)
        val others = spyFu flatMap { spy =>
          val familyUserIds = user.id :: spy.otherUserIds.toList
          (isGranted(_.ModNote) ?? env.user.noteApi
            .forMod(familyUserIds)
            .logTimeIfGt(s"$username noteApi.forMod", 2 seconds)) zip
            env.playban.api
              .bans(familyUserIds)
              .logTimeIfGt(s"$username playban.bans", 2 seconds) zip
            lila.security.UserSpy.withMeSortedWithEmails(env.user.repo, user, spy) map {
              case ((notes, bans), othersWithEmail) =>
                html.user.mod.otherUsers(
                  user,
                  spy,
                  othersWithEmail,
                  notes,
                  bans,
                  nbOthers,
                  showIpPrint = showIpPrint,
                )
            }
        }
        val identification = spyFu map { spy =>
          showIpPrint ?? html.user.mod.identification(spy)
        }
        val assess = isGranted(_.ViewBlurs) ?? {
          env.mod.assessApi.getPlayerAggregateAssessmentWithGames(user.id) flatMap {
            _ ?? { as =>
              env.user.lightUserApi
                .preloadMany(as.games.flatMap(_.userIds)) inject html.user.mod.assessments(as)
            }
          }
        }
        implicit val extractor = EventSource.EventDataExtractor[Frag](_.render)
        Ok.chunked {
          modZoneSegment(actions, "actions", user) merge
            modZoneSegment(modZoneLog(user), "modLog", user) merge
            modZoneSegment(plan, "plan", user) merge
            modZoneSegment(modZoneReports(user), "reportLog", user) merge
            modZoneSegment(modZoneNotes(user), "notes", user) merge
            modZoneSegment(prefs, "prefs", user) merge
            modZoneSegment(rageSit, "rageSit", user) merge
            modZoneSegment(others, "others", user) merge
            modZoneSegment(identification, "identification", user) merge
            modZoneSegment(assess, "assess", user) via
            EventSource.flow
        }.as(ContentTypes.EVENT_STREAM) pipe noProxyBuffer
    }
  }

  private def modZoneLog(user: UserModel)(implicit ctx: Context): Fu[Frag] =
    for {
      history <- env.mod.logApi.userHistory(user.id)
      appeal  <- env.appeal.api.get(user)
    } yield html.user.mod.modLog(history, appeal)

  private def modZoneReports(user: UserModel)(implicit ctx: Context): Fu[Frag] =
    for {
      reports <- env.report.api.byAndAbout(user, 20)
      _       <- env.user.lightUserApi.preloadMany(reports.userIds)
    } yield html.user.mod.reports(user, reports)

  private def modZoneNotes(user: UserModel)(implicit ctx: Context): Fu[Frag] = {
    import lila.app.ui.ScalatagsExtensions.LilaFragZero
    (isGranted(_.ModNote) || isGranted(_.SeeReport)) ?? {
      for {
        notes <- env.user.noteApi.forMod(user.id, withDox = isGranted(_.Doxing))
        _     <- env.user.lightUserApi.preloadMany(notes.map(_.from))
      } yield html.user.mod.notes(user, notes)
    }
  }

  // the sections that a mod action can change
  protected[controllers] def renderModZoneActions(username: String)(implicit ctx: Context) =
    env.user.repo withEmails username orFail s"No such user $username" flatMap {
      case UserModel.WithEmails(user, emails) =>
        for {
          erased <- env.user.repo.isErased(user)
          actions = html.user.mod.actions(user, emails, erased)
          others <- isGranted(_.UserSpy) ?? {
            List(modZoneReports(user), modZoneLog(user), modZoneNotes(user)).sequenceFu
          }
        } yield Ok(html.user.mod.sections(actions :: others))
    }

  protected[controllers] def modZoneActionsOr(
      username: String,
  )(orElse: => Result)(implicit ctx: Context): Fu[Result] =
    if (HTTPRequest isXhr ctx.req) renderModZoneActions(username)
    else fuccess(orElse)

  def writeNote(username: String) =
    AuthBody { implicit ctx => me =>
      doWriteNote(username, me)(
        err = form => user => renderShow(user, Results.BadRequest, form.some),
        suc = Redirect(routes.User.show(username).url + "?note").flashSuccess,
      )(ctx.body)
    }

  def apiWriteNote(username: String) =
    ScopedBody(_.Msg.Write) { implicit req => me =>
      doWriteNote(username, me)(
        err = err => _ => jsonFormErrorDefaultLang(err),
        suc = jsonOkResult,
      )
    }

  private def doWriteNote(
      username: String,
      me: UserModel,
  )(err: Form[_] => UserModel => Fu[Result], suc: => Result)(implicit req: Request[_]) =
    env.user.repo named username flatMap {
      _ ?? { user =>
        env.user.forms.note
          .bindFromRequest()
          .fold(
            e => err(e)(user),
            data =>
              {
                val isMod = data.mod && isGranted(_.ModNote, me)
                env.user.noteApi.write(user, data.text, me, isMod, isMod && ~data.dox)
              } inject suc,
          )
      }
    }

  def deleteNote(id: String) =
    Auth { implicit ctx => me =>
      OptionFuResult(env.user.noteApi.byId(id)) { note =>
        (note.isFrom(me) && !note.mod) ?? {
          env.user.noteApi.delete(note._id) inject Redirect(routes.User.show(note.to).url + "?note")
        }
      }
    }

  def opponents =
    Auth { implicit ctx => me =>
      for {
        ops         <- env.game.favoriteOpponents(me.id)
        followables <- env.pref.api.followables(ops map (_._1.id))
        relateds <-
          ops
            .zip(followables)
            .map { case ((u, nb), followable) =>
              relationApi.fetchRelation(me.id, u.id) map {
                lila.relation.Related(u, nb.some, followable, _)
              }
            }
            .sequenceFu
      } yield html.user.opponents(me, relateds)
    }

  def perfStat(username: String, perfKey: String) =
    Open { implicit ctx =>
      OptionFuResult(env.user.repo named username) { u =>
        if ((u.disabled || (u.lame && !ctx.is(u))) && !isGranted(_.UserSpy)) notFound
        else
          PerfType.byKey(perfKey).filter(PerfType.nonPuzzle.contains).fold(notFound) { perfType =>
            for {
              ranks       <- env.user.cached rankingsOf u.id
              oldPerfStat <- env.perfStat.get(u, perfType)
              perfStat = oldPerfStat.copy(playStreak = oldPerfStat.playStreak.checkCurrent)
              distribution <- u.perfs(perfType).established ?? {
                env.user.rankingApi.monthlyRatingDistribution(perfType) dmap some
              }
              percentile = distribution.map { distrib =>
                lila.user.Stat.percentile(distrib, u.perfs(perfType).intRating) match {
                  case (under, sum) => Math.round(under * 1000.0 / sum) / 10.0
                }
              }
              ratingChart <- env.history.ratingChartApi(u)
              _ <- env.user.lightUserApi preloadMany { u.id :: perfStat.userIds.map(_.value) }
              response <- negotiate(
                html = Ok(
                  html.user.perfStat(u, ranks, perfType, percentile, perfStat, ratingChart),
                ).fuccess,
                json = getBool("graph").?? {
                  env.history.ratingChartApi.singlePerf(u, perfType).map(_.some)
                } map {
                  val data = env.perfStat.jsonView(u, perfStat, ranks get perfType, percentile)
                  _.fold(data) { graph =>
                    data + ("graph" -> graph)
                  }
                } map { Ok(_) },
              )
            } yield response
          }
      }
    }

  def autocomplete =
    Open { implicit ctx =>
      get("term", ctx.req).filter(_.nonEmpty).filter(lila.user.User.couldBeStartOfUsername) match {
        case None => BadRequest("No search term provided").fuccess
        case Some(term) if getBool("exists") =>
          env.user.repo nameExists term map { r =>
            Ok(JsBoolean(r))
          }
        case Some(term) =>
          {
            get("tour") match {
              case Some(tourId) => env.tournament.playerRepo.searchPlayers(tourId, term, 10)
              case _ =>
                ctx.me.ifTrue(getBool("friend")) match {
                  case Some(follower) =>
                    env.relation.api.searchFollowedBy(follower, term, 10) flatMap {
                      case Nil     => env.user.cached userIdsLike term
                      case userIds => fuccess(userIds)
                    }
                  case None => env.user.cached userIdsLike term
                }
            }
          } flatMap { userIds =>
            if (getBool("names")) env.user.lightUserApi.asyncMany(userIds) map { users =>
              Json toJson users.flatMap(_.map(_.name))
            }
            else if (getBool("object")) env.user.lightUserApi.asyncMany(userIds) map { users =>
              Json.obj(
                "result" -> JsArray(users.flatten.map { u =>
                  lila.common.LightUser.lightUserWrites
                    .writes(u)
                    .add("online" -> env.socket.isOnline(u.id))
                }),
              )
            }
            else fuccess(Json toJson userIds)
          } map { Ok(_) as JSON }
      }
    }

  def myself =
    Auth { _ => me =>
      fuccess(Redirect(routes.User.show(me.username)))
    }

  def newPlayer =
    Open { implicit ctx =>
      pageHit
      Ok(html.user.newPlayer()).fuccess
    }

}
