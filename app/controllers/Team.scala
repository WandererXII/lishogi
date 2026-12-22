package controllers

import scala.concurrent.duration._

import play.api.data.Form
import play.api.data.Forms._
import play.api.libs.json._
import play.api.mvc._
import views._

import lila.api.Context
import lila.app._
import lila.common.HTTPRequest
import lila.common.IpAddress
import lila.common.config.MaxPerSecond
import lila.common.paginator.Paginator
import lila.hub.LightTeam
import lila.i18n.I18nKeys.{ team => trans }
import lila.security.Granter
import lila.team.Joined
import lila.team.Motivate
import lila.team.{ Team => TeamModel }
import lila.user.{ User => UserModel }

final class Team(
    env: Env,
    apiC: => Api,
) extends LilaController(env) {

  private def forms     = env.team.forms
  private def api       = env.team.api
  private def paginator = env.team.paginator

  def all(page: Int) =
    Open { implicit ctx =>
      paginator popularTeams page map {
        html.team.list.all(_)
      }
    }

  def home(page: Int) =
    Open { implicit ctx =>
      ctx.me.??(api.hasTeams) map {
        case true  => Redirect(routes.Team.mine)
        case false => Redirect(routes.Team.all(page))
      }
    }

  def show(id: String, page: Int) =
    Open { implicit ctx =>
      OptionFuOk(api team id) { renderTeam(_, page) }
    }

  private val SearchRateLimitPerIP = new lila.memo.RateLimit[IpAddress](
    credits = 50,
    duration = 5.minutes,
    key = "search.team.ip",
    enforce = env.net.rateLimit.value,
  )

  def search(text: String, page: Int) =
    OpenBody { implicit ctx =>
      if (text.trim.isEmpty) paginator popularTeams page map { pag => Ok(html.team.list.all(pag)) }
      else
        SearchRateLimitPerIP(HTTPRequest lastRemoteAddress ctx.req) {
          env.teamSearch(text, page) map { pag => Ok(html.team.list.search(text, pag)) }
        }(rateLimitedFu)
    }

  private def renderTeam(team: TeamModel, page: Int)(implicit ctx: Context) =
    for {
      info    <- env.teamInfo(team, ctx.me)
      members <- paginator.teamMembers(team, page)
      hasChat = canHaveChat(team, info)
      version <- hasChat ?? env.team.version(team.id).dmap(some)
      chat <-
        hasChat ?? env.chat.api.cached
          .findMine(lila.chat.Chat.Id(team.id), ctx.me)
          .map(some)
      _ <- env.user.lightUserApi preloadMany {
        info.userIds ::: chat.??(_.chat.userIds)
      }
    } yield html.team.show(team, members, info, chat, version)

  private def canHaveChat(team: TeamModel, info: lila.app.mashup.TeamInfo)(implicit
      ctx: Context,
  ): Boolean =
    team.enabled && !team.isChatFor(_.NONE) && ctx.noKid && HTTPRequest.isHuman(ctx.req) && {
      (team.isChatFor(_.LEADERS) && ctx.userId.exists(team.leaders)) ||
      (team.isChatFor(_.MEMBERS) && info.mine) ||
      isGranted(_.ChatTimeout)
    }

  def users(teamId: String) =
    Action.async { implicit req =>
      env.team.teamRepo.enabled(teamId) flatMap {
        _ ?? { team =>
          apiC.jsonStream {
            env.team
              .memberStream(team, MaxPerSecond(20))
              .map(env.api.userApi.one)
          }.fuccess
        }
      }
    }

  def tournaments(teamId: String) =
    Open { implicit ctx =>
      env.team.teamRepo.enabled(teamId) flatMap {
        _ ?? { team =>
          env.teamInfo.tournaments(team, 30, 30) map { tours =>
            Ok(html.team.tournaments.page(team, tours))
          }
        }
      }
    }

  def edit(id: String) =
    Auth { implicit ctx => _ =>
      WithOwnedTeam(id) { team =>
        fuccess(html.team.form.edit(team, forms edit team))
      }
    }

  def update(id: String) =
    AuthBody { implicit ctx => me =>
      WithOwnedTeam(id) { team =>
        implicit val req = ctx.body
        forms
          .edit(team)
          .bindFromRequest()
          .fold(
            err => BadRequest(html.team.form.edit(team, err)).fuccess,
            data =>
              api.update(team, data, me) inject Redirect(routes.Team.show(team.id)).flashSuccess,
          )
      }
    }

  def kickForm(id: String) =
    Auth { implicit ctx => me =>
      WithOwnedTeam(id) { team =>
        env.team.memberRepo userIdsByTeam team.id map { userIds =>
          html.team.admin.kick(team, userIds.filter(u => u != me.id && api.canKick(team, u, me)))
        }
      }
    }

  def kick(id: String) =
    AuthBody { implicit ctx => me =>
      WithOwnedTeam(id) { team =>
        implicit val req = ctx.body
        val username     = forms.selectMember.bindFromRequest().value
        val redirect     = Redirect(routes.Team.show(team.id))
        if (username.exists(!api.canKick(team, _, me)))
          redirect.flashFailure(trans.cannotKickCreator.txt()).fuccess
        else
          username ?? { api.kick(team, _, me) } map { kicked =>
            if (kicked) redirect.flashSuccess
            else redirect.flashFailure(trans.userNotInTeam.txt())
          }
      }
    }
  def kickUser(teamId: String, userId: String) =
    Scoped(_.Team.Write) { _ => me =>
      env.team.teamRepo.enabled(teamId) flatMap {
        _ ?? { team =>
          if (!team.leaders(me.id)) Forbidden(jsonError("Not your team")).fuccess
          else if (!api.canKick(team, userId, me))
            Forbidden(jsonError("You cannot kick the creator of the team")).fuccess
          else api.kick(team, userId, me) inject jsonOkResult
        }
      }
    }

  def leadersForm(id: String) =
    Auth { implicit ctx => _ =>
      WithOwnedTeam(id) { team =>
        Ok(html.team.admin.leaders(team, forms leaders team)).fuccess
      }
    }

  def leaders(id: String) =
    AuthBody { implicit ctx => me =>
      WithOwnedTeam(id) { team =>
        implicit val req = ctx.body
        forms.leaders(team).bindFromRequest().value ?? {
          api.setLeaders(team, _, me, isGranted(_.ManageTeam))
        } map { res =>
          val redirect = Redirect(routes.Team.show(team.id))
          res match {
            case Some(ignored) if ignored.isEmpty => redirect.flashSuccess
            case Some(_) =>
              redirect.flashSuccess(trans.leadersSavedWithoutNonMembers.txt())
            case _ => redirect.flashFailure(trans.leadersNotChanged.txt())
          }
        }
      }
    }

  def close(id: String) =
    Secure(_.ManageTeam) { implicit ctx => me =>
      OptionFuResult(api team id) { team =>
        (api delete team) >>
          env.mod.logApi.deleteTeam(me.id, team.name, team.description) inject
          Redirect(routes.Team all 1).flashSuccess
      }
    }

  def disable(id: String) =
    Auth { implicit ctx => me =>
      WithOwnedTeam(id) { team =>
        (api disable team) >>
          !team.leaders(me.id) ?? {
            env.mod.logApi.disableTeam(me.id, team.name, team.description)
          } inject
          Redirect(routes.Team show id).flashSuccess
      }
    }

  def form =
    Auth { implicit ctx => me =>
      LimitPerWeek(me) {
        JoinLimit(me) {
          forms.anyCaptcha map { captcha =>
            Ok(html.team.form.create(forms.create, captcha))
          }
        }
      }
    }

  def create =
    AuthBody { implicit ctx => implicit me =>
      LimitPerWeek(me) {
        JoinLimit(me) {
          implicit val req = ctx.body
          forms.create
            .bindFromRequest()
            .fold(
              err =>
                forms.anyCaptcha map { captcha =>
                  BadRequest(html.team.form.create(err, captcha))
                },
              data =>
                api.create(data, me) map { team =>
                  Redirect(routes.Team.show(team.id)).flashSuccess
                },
            )
        }
      }
    }

  def mine =
    Auth { implicit ctx => me =>
      api mine me map {
        html.team.list.mine(_)
      }
    }

  def leader =
    Auth { implicit ctx => me =>
      env.team.teamRepo enabledTeamsByLeader me.id map {
        html.team.list.ledByMe(_)
      }
    }

  def join(id: String) =
    AuthOrScopedBody(_.Team.Write)(
      auth = implicit ctx =>
        me =>
          JoinLimit(me) {
            negotiate(
              html = api.join(id, me, none) flatMap {
                case Some(Joined(team)) =>
                  Redirect(routes.Team.show(team.id)).flashSuccess.fuccess
                case Some(Motivate(team)) =>
                  Redirect(routes.Team.requestForm(team.id)).flashSuccess.fuccess
                case _ => notFound(ctx)
              },
              json = {
                implicit val body = ctx.body
                forms.apiRequest
                  .bindFromRequest()
                  .fold(
                    newJsonFormError,
                    msg =>
                      api.join(id, me, msg) flatMap {
                        case Some(Joined(_)) => jsonOkResult.fuccess
                        case Some(Motivate(_)) =>
                          BadRequest(
                            jsonError("This team requires confirmation."),
                          ).fuccess
                        case _ => notFoundJson("Team not found")
                      },
                  )
              },
            )
          },
      scoped = implicit req =>
        me => {
          implicit val lang = reqLang
          forms.apiRequest
            .bindFromRequest()
            .fold(
              newJsonFormError,
              msg =>
                api.hasTooManyTeams(me) flatMap {
                  case true => TooManyTeamsJson.fuccess
                  case _ =>
                    api.join(id, me, msg) flatMap {
                      case Some(Joined(_)) => jsonOkResult.fuccess
                      case Some(Motivate(_)) =>
                        Forbidden(
                          jsonError(
                            "This team requires confirmation, and is not owned by the oAuth app owner.",
                          ),
                        ).fuccess
                      case _ => notFoundJson("Team not found")
                    }
                },
            )
        },
    )

  def subscribe(teamId: String) = {
    def doSub(req: Request[_], me: UserModel) =
      Form(single("v" -> boolean))
        .bindFromRequest()(req, formBinding)
        .fold(_ => funit, v => api.subscribe(teamId, me.id, v))
    AuthOrScopedBody(_.Team.Write)(
      auth = ctx => me => doSub(ctx.body, me) inject Redirect(routes.Team.show(teamId)),
      scoped = req => me => doSub(req, me) inject jsonOkResult,
    )
  }

  def requests =
    Auth { implicit ctx => me =>
      import lila.memo.CacheApi._
      env.team.cached.nbRequests invalidate me.id
      api requestsWithUsers me map { html.team.request.all(_) }
    }

  def requestForm(id: String) =
    Auth { implicit ctx => me =>
      JoinLimit(me) {
        OptionFuOk(api.requestable(id, me)) { team =>
          forms.anyCaptcha map { html.team.request.requestForm(team, forms.request, _) }
        }
      }
    }

  def requestCreate(id: String) =
    AuthBody { implicit ctx => me =>
      JoinLimit(me) {
        OptionFuResult(api.requestable(id, me)) { team =>
          implicit val req = ctx.body
          forms.request
            .bindFromRequest()
            .fold(
              err =>
                forms.anyCaptcha map { captcha =>
                  BadRequest(html.team.request.requestForm(team, err, captcha))
                },
              setup =>
                api.createRequest(team, me, setup.message) inject Redirect(
                  routes.Team.show(team.id),
                ).flashSuccess,
            )
        }
      }
    }

  def requestProcess(requestId: String) =
    AuthBody { implicit ctx => me =>
      import cats.implicits._
      OptionFuResult(for {
        requestOption <- api request requestId
        teamOption <- requestOption.??(req =>
          env.team.teamRepo.byLeader(req.team, me.id).dmap(_.filter(_.enabled)),
        )
      } yield (teamOption, requestOption).mapN((_, _))) { case (team, request) =>
        implicit val req = ctx.body
        forms.processRequest
          .bindFromRequest()
          .fold(
            _ => Redirect(routes.Team.show(team.id)).fuccess,
            { case (decision, url) =>
              api.processRequest(team, request, (decision == "accept")) map {
                case true => Redirect(url)
                case _ =>
                  Redirect(url).flashFailure(trans.userJoinedTooManyTeams.txt())
              }
            },
          )
      }
    }

  def quit(id: String) =
    AuthOrScoped(_.Team.Write)(
      auth = implicit ctx =>
        me =>
          OptionFuResult(api.cancelRequest(id, me) orElse api.quit(id, me)) { team =>
            negotiate(
              html = Redirect(routes.Team.show(team.id)).flashSuccess.fuccess,
              json = jsonOkResult.fuccess,
            )
          }(ctx),
      scoped = _ =>
        me =>
          api.quit(id, me) flatMap {
            _.fold(notFoundJson())(_ => jsonOkResult.fuccess)
          },
    )

  def autocomplete =
    Action.async { req =>
      get("term", req).filter(_.nonEmpty) match {
        case None => BadRequest("No search term provided").fuccess
        case Some(term) =>
          for {
            teams <- api.autocomplete(term, 10)
            _     <- env.user.lightUserApi preloadMany teams.map(_.createdBy)
          } yield Ok {
            JsArray(teams map { team =>
              Json.obj(
                "id"    -> team.id,
                "name"  -> team.name,
                "owner" -> env.user.lightUserApi.sync(team.createdBy).fold(team.createdBy)(_.name),
                "members" -> team.nbMembers,
              )
            })
          } as JSON
      }
    }

  def pmAll(id: String) =
    Auth { implicit ctx => _ =>
      WithOwnedOpenTeam(id) { team =>
        env.tournament.api
          .visibleByTeam(team.id, 0, 20)
          .dmap(_.next)
          .map { tours =>
            Ok(html.team.admin.pmAll(team, forms.pmAll, tours))
          }
      }
    }

  def pmAllSubmit(id: String) =
    AuthOrScopedBody(_.Team.Write)(
      auth = implicit ctx =>
        me =>
          WithOwnedOpenTeam(id) { team =>
            implicit val req = ctx.body
            def formPage(form: Form[_]) =
              env.tournament.api
                .visibleByTeam(team.id, 0, 20)
                .dmap(_.next)
                .map { tours =>
                  html.team.admin.pmAll(team, form, tours)
                }
            doPmAll(team, me).fold(
              err => formPage(err) map { BadRequest(_) },
              {
                case true => Redirect(routes.Team.show(team.id)).flashSuccess.fuccess
                case _ =>
                  formPage(
                    forms.pmAll.bindFromRequest().withError("message", trans.messageAllLimit.key),
                  ) map { rateLimited(_) }
              },
            )
          },
      scoped = implicit req =>
        me =>
          env.team.teamRepo.enabled(id) flatMap {
            _.filter(_ leaders me.id) ?? { team =>
              doPmAll(team, me).fold(
                err => BadRequest(errorsAsJson(err)(reqLang)).fuccess,
                sent =>
                  fuccess {
                    if (sent) jsonOkResult
                    else rateLimited(jsonError(trans.messageAllLimit.txt()(reqLang)))
                  },
              )
            }
          },
    )

  // API

  private def preloadLeaders(teams: Seq[TeamModel]): Funit =
    env.user.lightUserApi.preloadMany(teams.flatMap(t => t.leaders + t.createdBy))

  def apiAll(page: Int) =
    Action.async {
      import env.team.jsonView._
      import lila.common.paginator.PaginatorJson._
      JsonFuOk {
        paginator popularTeams page flatMap { pager =>
          preloadLeaders(pager.currentPageResults) inject pager
        }
      }
    }

  def apiShow(id: String) =
    Open { ctx =>
      JsonOptionOk {
        api team id flatMap {
          _ ?? { team =>
            for {
              joined    <- ctx.userId.?? { api.belongsTo(id, _) }
              requested <- ctx.userId.ifFalse(joined).?? { env.team.requestRepo.exists(id, _) }
              _         <- preloadLeaders(List(team))
            } yield {
              env.team.jsonView.teamWrites.writes(team) ++ Json
                .obj(
                  "enabled"   -> team.enabled,
                  "joined"    -> joined,
                  "requested" -> requested,
                )
            }.some
          }
        }
      }
    }

  def apiSearch(text: String, page: Int) =
    Action.async { req =>
      import env.team.jsonView._
      import lila.common.paginator.PaginatorJson._
      def preloaded(pager: Fu[Paginator[TeamModel]]) =
        pager flatMap { p => preloadLeaders(p.currentPageResults) inject p }
      if (text.trim.isEmpty) JsonFuOk(preloaded(paginator popularTeams page))
      else
        SearchRateLimitPerIP(HTTPRequest lastRemoteAddress req) {
          JsonFuOk(preloaded(env.teamSearch(text, page)))
        }(rateLimitedFu)
    }

  def apiTeamsOf(username: String) =
    Action.async {
      import env.team.jsonView._
      JsonFuOk {
        api teamsOf username flatMap { teams =>
          preloadLeaders(teams) inject teams
        }
      }
    }

  // false if the rate limit prevented sending
  private def doPmAll(team: TeamModel, me: UserModel)(implicit
      req: Request[_],
  ): Either[Form[_], Boolean] =
    forms.pmAll
      .bindFromRequest()
      .fold(
        err => Left(err),
        msg =>
          Right {
            PmAllLimitPerUser[Boolean](me.id) {
              // kept in English: ui/msg enhance.ts replaces it with a translated unsubscribe button
              val url = s"${env.net.baseUrl}${routes.Team.show(team.id)}"
              val full = s"""$msg
---
You received this because you are subscribed to messages of the team $url."""
              env.msg.api
                .multiPost(me, env.team.memberStream.subscribedIds(team, MaxPerSecond(50)), full)
              true // we don't wait for the stream to complete, it would make lishogi time out
            }(false)
          },
      )

  private val PmAllLimitPerUser = lila.memo.RateLimit.composite[lila.user.User.ID](
    key = "team.pm.all",
    enforce = env.net.rateLimit.value,
  )(
    ("fast", 1, 3.minutes),
    ("slow", 6, 24.hours),
  )

  private def LimitPerWeek[A <: Result](
      me: UserModel,
  )(a: => Fu[A])(implicit ctx: Context): Fu[Result] =
    api.countCreatedRecently(me) flatMap { count =>
      if (count > 10 || (count > 3 && !Granter(_.ManageTeam)(me)))
        Forbidden(views.html.site.message.teamCreateLimit).fuccess
      else a
    }

  private def TooManyTeamsJson = BadRequest(jsonError("You have joined too many teams"))

  private def JoinLimit(me: UserModel)(a: => Fu[Result])(implicit ctx: Context): Fu[Result] =
    api.hasTooManyTeams(me) flatMap {
      case true =>
        negotiate(
          html = BadRequest(views.html.site.message.teamJoinLimit).fuccess,
          json = TooManyTeamsJson.fuccess,
        )
      case _ => a
    }

  // leaders can't act on closed teams, only mods
  private def WithOwnedTeam(
      teamId: String,
  )(f: TeamModel => Fu[Result])(implicit ctx: Context): Fu[Result] =
    OptionFuResult(api team teamId) { team =>
      if ((team.enabled && ctx.userId.exists(team.leaders.contains)) || isGranted(_.ManageTeam))
        f(team)
      else Redirect(routes.Team.show(team.id)).fuccess
    }

  private def WithOwnedOpenTeam(
      teamId: String,
  )(f: TeamModel => Fu[Result])(implicit ctx: Context): Fu[Result] =
    WithOwnedTeam(teamId) { team =>
      if (team.enabled) f(team)
      else Redirect(routes.Team.show(team.id)).fuccess
    }

  private[controllers] def teamsIBelongTo(me: lila.user.User): Fu[List[LightTeam]] =
    api mine me map { _.map(_.light) }

}
