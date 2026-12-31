package controllers

import play.api.libs.json._
import play.api.mvc._
import views.html

import lila.api.Context
import lila.app._
import lila.user.TotpSecret
import lila.user.{ User => UserModel }

final class Account(
    env: Env,
    auth: Auth,
) extends LilaController(env) {

  private def rateLimits = env.security.rateLimits

  def profile =
    Auth { implicit ctx => me =>
      Ok(html.account.profile(me, env.user.forms profileOf me)).fuccess
    }

  def username =
    Auth { implicit ctx => me =>
      Ok(html.account.username(me, env.user.forms usernameOf me)).fuccess
    }

  def profileApply =
    AuthBody { implicit ctx => me =>
      implicit val req: Request[_] = ctx.body
      val form                     = env.user.forms.profile.bindFromRequest()
      form.fold(
        err =>
          negotiate(
            html = BadRequest(html.account.profile(me, err)).fuccess,
            json = BadRequest(errorsAsJson(err)).fuccess,
          ),
        data => {
          // The bio field is not rendered in kid mode, keep the saved one then
          val profile =
            if (form.data contains "bio") data
            else data.copy(bio = me.profileOrDefault.bio)
          env.user.repo.setProfile(me.id, profile) >>-
            env.user.lightUserApi.invalidate(me.id) >>
            negotiate(
              html = Redirect(routes.User show me.username).flashSuccess.fuccess,
              json = jsonOkResult.fuccess,
            )
        },
      )
    }

  def usernameApply =
    AuthBody { implicit ctx => me =>
      implicit val req: Request[_] = ctx.body
      FormFuResult(env.user.forms.username(me)) { err =>
        fuccess(html.account.username(me, err))
      } { username =>
        env.user.repo
          .setUsernameCased(me.id, username) >>-
          env.user.lightUserApi.invalidate(me.id) inject
          Redirect(routes.User show me.username).flashSuccess recover { case e =>
            BadRequest(
              html.account.username(me, env.user.forms.username(me).withGlobalError(e.getMessage)),
            )
          }
      }
    }

  def info =
    Auth { implicit ctx => me =>
      negotiate(
        html = notFound,
        json = env.relation.api.countFollowers(me.id) zip
          env.pref.api.getPref(me) zip
          env.round.proxyRepo.urgentGames(me) zip
          env.challenge.api.countInFor.get(me.id) zip
          env.playban.api.currentBan(me.id) map {
            case ((((nbFollowers, prefs), povs), nbChallenges), playban) =>
              Ok {
                import lila.pref.JsonView._
                env.user.jsonView(me) ++ Json
                  .obj(
                    "prefs"        -> prefs,
                    "nowPlaying"   -> JsArray(povs take 50 map env.api.lobbyApi.nowPlaying),
                    "nbFollowers"  -> nbFollowers,
                    "nbChallenges" -> nbChallenges,
                  )
                  .add("kid" -> me.kid)
                  .add("troll" -> me.marks.troll)
                  .add("playban" -> playban)
              }.withHeaders(CACHE_CONTROL -> s"max-age=15")
          },
      )
    }

  def nowPlaying =
    Auth { implicit ctx => me =>
      negotiate(
        html = notFound,
        json = doNowPlaying(me, ctx.req),
      )
    }

  def apiMe =
    Scoped() { req => me =>
      // tokens of others may lack the scope to know about these
      env.security.api.mobileUser(req).dmap(_.exists(_.isDefined)) flatMap {
        case true  => ownJson(me, withPlayban = getBool("playban", req))
        case false => env.api.userApi.extended(me, me.some)
      } dmap { JsonOk(_) }
    }

  private[controllers] def ownJson(me: UserModel, withPlayban: Boolean): Fu[JsObject] =
    env.api.userApi.extended(me, me.some) zip
      withPlayban.??(env.playban.api.currentBan(me.id)) dmap { case (json, playban) =>
        json.add("kid" -> me.kid).add("playban" -> playban)
      }

  def apiNowPlaying =
    Scoped() { req => me =>
      doNowPlaying(me, req)
    }

  private def doNowPlaying(me: lila.user.User, req: RequestHeader) =
    env.round.proxyRepo.urgentGames(me) map { povs =>
      Ok(
        Json.obj(
          "nowPlaying"   -> nowPlayingJson(povs, getInt("nb", req) | 9),
          "nbNowPlaying" -> povs.size,
        ),
      )
    }

  private[controllers] def nowPlayingJson(povs: List[lila.game.Pov], nb: Int) =
    JsArray(povs take (nb atMost 50) map env.api.lobbyApi.nowPlaying)

  def passwd =
    Auth { implicit ctx => me =>
      env.user.forms passwd me map { form =>
        Ok(html.account.passwd(form))
      }
    }

  def passwdApply =
    AuthBody { implicit ctx => me =>
      rateLimits.ownPasswordHash(me.id, ctx.req) { _ =>
        implicit val req = ctx.body
        env.user.forms passwd me flatMap { form =>
          FormFuResult(form) { err =>
            fuccess(html.account.passwd(err))
          } { data =>
            val currentSessionId = ~lila.common.HTTPRequest.userSessionId(ctx.req)
            env.user.authenticator.setPassword(me.id, UserModel.ClearPassword(data.newPasswd1)) >>
              env.security.store.closeUserExceptSessionId(me.id, currentSessionId) >>
              env.oAuth.tokenApi.revokeMobile(me.id) >>
              env.push.webSubscriptionApi.unsubscribeByUserExceptSession(me, currentSessionId) >>
              env.push.unregisterDevices(me) inject
              Redirect(routes.Account.passwd).flashSuccess
          }
        }
      }(rateLimitedFu)
    }

  private def emailForm(user: UserModel) =
    env.user.repo email user.id flatMap {
      env.security.forms.changeEmail(user, _)
    }

  def email =
    Auth { implicit ctx => me =>
      if (getBool("check")) Ok(auth.renderCheckYourEmail).fuccess
      else
        emailForm(me) map { form =>
          Ok(html.account.email(form))
        }
    }

  def apiEmail =
    Scoped(_.Email.Read) { _ => me =>
      env.user.repo email me.id map {
        _ ?? { email =>
          JsonOk(Json.obj("email" -> email.value))
        }
      }
    }

  def emailApply =
    AuthBody { implicit ctx => me =>
      rateLimits.ownPasswordHash(me.id, ctx.req) { _ =>
        implicit val req = ctx.body
        env.security.forms.preloadEmailDns >> emailForm(me).flatMap { form =>
          FormFuResult(form) { err =>
            fuccess(html.account.email(err))
          } { data =>
            val email = env.security.emailAddressValidator
              .validate(data.realEmail) err s"Invalid email ${data.email}"
            val newUserEmail = lila.security.EmailConfirm.UserEmail(me.username, email.acceptable)
            rateLimits.emailConfirm(newUserEmail, ctx.req) {
              env.security.emailChange
                .send(me, newUserEmail.email)
                .logFailure(lila.log("auth"), e => s"emailChange: ${e.getMessage}")
              Redirect(routes.Account.email).flashSuccess {
                lila.i18n.I18nKeys.checkYourEmail.txt()
              }.fuccess
            }(rateLimitedFu)
          }
        }
      }(rateLimitedFu)
    }

  def emailConfirm(token: String) =
    Open { implicit ctx =>
      import lila.security.EmailChange.Result
      ctx.me match {
        case None =>
          fuccess {
            Redirect(routes.Auth.login) withCookies
              env.lilaCookie.session(env.security.api.AccessUri, ctx.req.uri)
          }
        case Some(me) =>
          env.security.emailChange.confirm(me, token) map {
            case Result.Confirmed =>
              Redirect(routes.Account.email).flashSuccess
            case Result.EmailTaken =>
              Redirect(routes.Account.email)
                .flashFailure(lila.i18n.I18nKeys.`error.email_unique`.txt())
            case Result.InvalidToken =>
              Redirect(routes.Account.email)
                .flashFailure(lila.i18n.I18nKeys.linkInvalidOrOtherAccount.txt())
          }
      }
    }

  def emailConfirmHelp =
    OpenBody { implicit ctx =>
      import lila.security.EmailConfirm.Help._
      ctx.me match {
        case Some(me) =>
          Redirect(routes.User.show(me.username)).fuccess
        case None if get("username").isEmpty =>
          Ok(html.account.emailConfirmHelp(helpForm, none)).fuccess
        case None =>
          implicit val req = ctx.body
          helpForm
            .bindFromRequest()
            .fold(
              err => BadRequest(html.account.emailConfirmHelp(err, none)).fuccess,
              username =>
                rateLimits.emailConfirmHelp(ctx.req) {
                  getStatus(env.user.repo, username) map { status =>
                    Ok(html.account.emailConfirmHelp(helpForm fill username, status.some))
                  }
                }(rateLimitedFu),
            )
      }
    }

  def twoFactor =
    Auth { implicit ctx => me =>
      if (me.totpSecret.isDefined)
        env.security.forms.disableTwoFactor(me) map { form =>
          html.account.twoFactor.disable(me, form)
        }
      else
        env.security.forms.setupTwoFactor(me) map { form =>
          html.account.twoFactor.setup(me, form)
        }
    }

  def setupTwoFactor =
    AuthBody { implicit ctx => me =>
      if (me.totpSecret.isDefined) Redirect(routes.Account.twoFactor).fuccess
      else
        rateLimits.ownPasswordHash(me.id, ctx.req) { _ =>
          implicit val req     = ctx.body
          val currentSessionId = ~lila.common.HTTPRequest.userSessionId(ctx.req)
          env.security.forms.setupTwoFactor(me) flatMap { form =>
            FormFuResult(form) { err =>
              fuccess(html.account.twoFactor.setup(me, err))
            } { data =>
              env.user.repo.setupTwoFactor(me.id, TotpSecret(data.secret)) >>
                env.security.store.closeUserExceptSessionId(me.id, currentSessionId) >>
                env.oAuth.tokenApi.revokeMobile(me.id) >>
                env.push.webSubscriptionApi.unsubscribeByUserExceptSession(me, currentSessionId) >>
                env.push.unregisterDevices(me) inject
                Redirect(routes.Account.twoFactor).flashSuccess
            }
          }
        }(rateLimitedFu)
    }

  def disableTwoFactor =
    AuthBody { implicit ctx => me =>
      rateLimits.ownPasswordHash(me.id, ctx.req) { _ =>
        implicit val req = ctx.body
        env.security.forms.disableTwoFactor(me) flatMap { form =>
          FormFuResult(form) { err =>
            fuccess(html.account.twoFactor.disable(me, err))
          } { _ =>
            env.user.repo.disableTwoFactor(me.id) inject
              Redirect(routes.Account.twoFactor).flashSuccess
          }
        }
      }(rateLimitedFu)
    }

  def close =
    Auth { implicit ctx => me =>
      for {
        form   <- env.security.forms closeAccount me
        patron <- env.plan.api userPatron me
      } yield Ok(html.account.close(me, form, patron))
    }

  def closeConfirm =
    AuthBody { implicit ctx => me =>
      rateLimits.ownPasswordHash(me.id, ctx.req) { _ =>
        implicit val req = ctx.body
        env.security.forms closeAccount me flatMap {
          _.bindFromRequest().fold(
            err =>
              negotiate(
                html = env.plan.api userPatron me map { patron =>
                  BadRequest(html.account.close(me, err, patron))
                },
                json = BadRequest(errorsAsJson(err)).fuccess,
              ),
            _ =>
              negotiate(
                html = env.closeAccount(me.id, self = true) inject {
                  Redirect(routes.User show me.username) withCookies env.lilaCookie.newSession
                },
                json = apiCloseRefusal(me) match {
                  case Some(refusal) => BadRequest(refusal).fuccess
                  case None          => env.closeAccount(me.id, self = true) inject NoContent
                },
              ),
          )
        }
      }(rateLimitedFu)
    }

  // closed accounts can always be reopened: don't pretend otherwise
  private def apiCloseRefusal(me: UserModel)(implicit req: Request[_]): Option[JsObject] = {
    import play.api.data._, Forms._
    Form(tuple("username" -> optional(text), "forever" -> boolean))
      .bindFromRequest()
      .fold(
        err => errorsAsJson(err)(lila.i18n.defaultLang).some,
        { case (username, forever) =>
          if (username.exists(UserModel.normalize(_) != me.id))
            Json.obj("username" -> Json.arr("This is not the username of your account")).some
          else forever option jsonError("Accounts cannot be closed forever")
        },
      )
  }

  def kid =
    Auth { implicit ctx => me =>
      env.security.forms toggleKid me map { form =>
        Ok(html.account.kid(me, form))
      }
    }
  def apiKid =
    Scoped(_.Preference.Read) { _ => me =>
      JsonOk(Json.obj("kid" -> me.kid)).fuccess
    }

  def kidPost =
    AuthBody { implicit ctx => me =>
      rateLimits.ownPasswordHash(me.id, ctx.req) { _ =>
        implicit val req = ctx.body
        env.security.forms toggleKid me flatMap { form =>
          form
            .bindFromRequest()
            .fold(
              err =>
                negotiate(
                  html = BadRequest(html.account.kid(me, err)).fuccess,
                  json = BadRequest(errorsAsJson(err)).fuccess,
                ),
              _ =>
                setKid(me, getBool("v")) >>
                  negotiate(
                    html = Redirect(routes.Account.kid).flashSuccess.fuccess,
                    json = jsonOkResult.fuccess,
                  ),
            )
        }
      }(rateLimitedFu)
    }

  def apiKidPost =
    Scoped(_.Preference.Write) { req => me =>
      setKid(me, getBool("v", req)) inject jsonOkResult
    }

  private def setKid(me: UserModel, kid: Boolean): Funit =
    env.user.repo.setKid(me, kid) >>
      (kid ?? env.notifyM.api.removePrivateMessagesFromPlayers(
        lila.notify.Notification.Notifies(me.id),
      )) >>
      (kid ?? env.team.api.kickFromChats(me.id))

  private def currentSessionId(implicit ctx: Context) =
    ~lila.common.HTTPRequest.userSessionId(ctx.req)

  def security =
    Auth { implicit ctx => me =>
      for {
        _                    <- env.security.api.dedup(me.id, ctx.req)
        sessions             <- env.security.store.openSessions(me.id, 50)
        clients              <- env.oAuth.tokenApi.listClients(me, 50)
        personalAccessTokens <- env.oAuth.tokenApi.countPersonal(me)
      } yield Ok(
        html.account
          .security(
            me,
            sessions,
            currentSessionId,
            clients,
            personalAccessTokens,
          ),
      )
    }

  def signout(sessionId: String) =
    Auth { implicit _ctx => me =>
      if (sessionId == "all")
        env.security.store.closeUserExceptSessionId(me.id, currentSessionId) >>
          env.oAuth.tokenApi.revokeMobile(me.id) >>
          env.push.webSubscriptionApi.unsubscribeByUserExceptSession(me, currentSessionId) >>
          env.push.unregisterDevices(me) inject
          Redirect(routes.Account.security).flashSuccess
      else
        env.security.store.closeUserAndSessionId(me.id, sessionId) >>
          env.push.webSubscriptionApi.unsubscribeBySession(sessionId) >>
          negotiate(html = Ok("ok").fuccess, json = jsonOkResult.fuccess)
    }

  def reopen =
    Open { implicit ctx =>
      auth.RedirectToProfileIfLoggedIn {
        env.security.forms.reopenWithCaptcha map { case (form, captcha) =>
          Ok(html.account.reopen.form(form, captcha))
        }
      }
    }

  def reopenApply =
    OpenBody { implicit ctx =>
      implicit val req = ctx.body
      env.security.forms.reopen
        .bindFromRequest()
        .fold(
          err =>
            env.security.forms.anyCaptcha map { captcha =>
              BadRequest(html.account.reopen.form(err, captcha, none))
            },
          data =>
            env.security.reopen.findClosed(data.username) flatMap {
              case Left((code, error)) =>
                lila.mon.user.auth.reopenRequest(code).increment()
                env.security.forms.reopenWithCaptcha map { case (form, captcha) =>
                  BadRequest(html.account.reopen.form(form, captcha, error.txt().some))
                }
              case Right(user) =>
                rateLimits.accountRecovery(data.realEmail, ctx.req) {
                  env.security.reopen
                    .sendIfAllowed(user, data.realEmail, env.mod.logApi.hasModClose _)
                    .logFailure(lila.log("auth"), _ => "reopen")
                  Redirect(routes.Account.reopenSent).fuccess
                }(auth.limitedDefault.zero.fuccess)
            },
        )
    }

  def reopenSent =
    Open { implicit ctx =>
      fuccess {
        Ok(html.account.reopen.sent)
      }
    }

  def reopenLogin(token: String) =
    Open { implicit ctx =>
      env.security.reopen.confirm(token, env.mod.logApi.hasModClose _) flatMap {
        case None => {
          lila.mon.user.auth.reopenConfirm("token_fail").increment()
          notFound
        }
        case Some(user) =>
          env.report.api.reopenReports(lila.report.Suspect(user)) >>
            auth.authenticateUser(user) >>-
            lila.mon.user.auth.reopenConfirm("success").increment().unit
      }
    }
}
