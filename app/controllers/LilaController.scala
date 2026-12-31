package controllers

import scala.annotation.nowarn
import scala.concurrent.ExecutionContext

import play.api.data.Form
import play.api.data.FormBinding
import play.api.http._
import play.api.i18n.Lang
import play.api.libs.json.JsArray
import play.api.libs.json.JsObject
import play.api.libs.json.JsString
import play.api.libs.json.Json
import play.api.libs.json.Writes
import play.api.mvc._

import akka.actor.Scheduler
import alleycats.Zero
import scalatags.Text.Frag

import lila.api.BodyContext
import lila.api.Context
import lila.api.HeaderContext
import lila.api.PageData
import lila.app._
import lila.app.ui.EmbedConfig
import lila.common.HTTPRequest
import lila.common.Nonce
import lila.common.paginator.Paginator
import lila.i18n.I18nLangPicker
import lila.notify.Notification.Notifies
import lila.oauth.OAuthScope
import lila.oauth.OAuthServer
import lila.security.FingerPrintedUser
import lila.security.Granter
import lila.security.Permission
import lila.user.UserContext
import lila.user.{ User => UserModel }

abstract private[controllers] class LilaController(val env: Env)
    extends BaseController
    with ContentTypes
    with RequestGetter
    with ResponseWriter {

  def controllerComponents                        = env.controllerComponents
  implicit def executionContext: ExecutionContext = env.executionContext
  implicit def scheduler: Scheduler               = env.scheduler

  implicit protected val LilaResultZero: Zero[Result] = Zero[Result](Results.NotFound)

  implicit final protected class LilaPimpedResult(result: Result) {
    def fuccess                           = scala.concurrent.Future successful result
    def flashSuccess(msg: String): Result = result.flashing("success" -> msg)
    def flashSuccess: Result              = flashSuccess("")
    def flashFailure(msg: String): Result = result.flashing("failure" -> msg)
    def flashFailure: Result              = flashFailure("")
    def enableSharedArrayBuffer(implicit req: RequestHeader): Result = result.withHeaders(
      "Cross-Origin-Opener-Policy" -> "same-origin",
      "Cross-Origin-Embedder-Policy" -> {
        if (HTTPRequest.supportsCredentialless(req)) "credentialless"
        else "require-corp"
      },
    )
    def noCache = result.withHeaders(
      CACHE_CONTROL -> "no-cache, no-store, must-revalidate",
      EXPIRES       -> "0",
    )

  }

  implicit protected def LilaFragToResult(frag: Frag): Result = Ok(frag)

  implicit protected lazy val formBinding: FormBinding =
    parse.formBinding(parse.DefaultMaxTextLength)

  protected val jsonOkBody   = Json.obj("ok" -> true)
  protected val jsonOkResult = Ok(jsonOkBody) as JSON

  protected val keyPages       = new KeyPages(env)
  protected val renderNotFound = keyPages.notFound _
  protected val rateLimited    = Results.TooManyRequests
  protected val rateLimitedFu  = rateLimited.fuccess

  implicit protected def LilaFunitToResult(
      @nowarn("cat=unused") funit: Funit,
  )(implicit req: RequestHeader): Fu[Result] =
    negotiate(
      html = fuccess(Ok("ok")),
      json = fuccess(jsonOkResult),
    )

  implicit def ctxLang(implicit ctx: Context): Lang                = ctx.lang
  implicit def ctxReq(implicit ctx: Context): RequestHeader        = ctx.req
  implicit def reqConfig(implicit req: RequestHeader): EmbedConfig = ui.EmbedConfig(req)
  def reqLang(implicit req: RequestHeader)                         = I18nLangPicker(req)

  protected def Open(f: Context => Fu[Result]): Action[Unit] =
    Open(parse.empty)(f)

  protected def Open[A](parser: BodyParser[A])(f: Context => Fu[Result]): Action[A] =
    Action.async(parser)(handleOpen(f, _))

  protected def OpenBody(f: BodyContext[_] => Fu[Result]): Action[AnyContent] =
    OpenBody(parse.anyContent)(f)

  protected def OpenBody[A](parser: BodyParser[A])(f: BodyContext[A] => Fu[Result]): Action[A] =
    Action.async(parser) { req =>
      withUser(req) { u =>
        makeCtx(req, u) flatMap f
      }
    }

  protected def OpenOrScoped(selectors: OAuthScope.Selector*)(
      open: Context => Fu[Result],
      scoped: RequestHeader => UserModel => Fu[Result],
  ): Action[Unit] =
    Action.async(parse.empty) { req =>
      if (HTTPRequest isOAuth req) handleScoped(selectors)(scoped)(req)
      else handleOpen(open, req)
    }

  private def handleOpen(f: Context => Fu[Result], req: RequestHeader): Fu[Result] =
    withUser(req) { u =>
      makeCtx(req, u) flatMap f
    }

  protected def AnonOrScoped(selectors: OAuthScope.Selector*)(
      anon: RequestHeader => Fu[Result],
      scoped: RequestHeader => UserModel => Fu[Result],
  ): Action[Unit] =
    Action.async(parse.empty) { req =>
      if (HTTPRequest isOAuth req) handleScoped(selectors)(scoped)(req)
      else anon(req)
    }

  protected def AnonOrScopedBody[A](parser: BodyParser[A])(selectors: OAuthScope.Selector*)(
      anon: Request[A] => Fu[Result],
      scoped: Request[A] => UserModel => Fu[Result],
  ): Action[A] =
    Action.async(parser) { req =>
      if (HTTPRequest isOAuth req) ScopedBody(parser)(selectors)(scoped)(req)
      else anon(req)
    }

  protected def AuthOrScoped(selectors: OAuthScope.Selector*)(
      auth: Context => UserModel => Fu[Result],
      scoped: RequestHeader => UserModel => Fu[Result],
  ): Action[Unit] =
    Action.async(parse.empty) { req =>
      if (HTTPRequest isOAuth req) handleScoped(selectors)(scoped)(req)
      else handleAuth(auth, req)
    }

  protected def AuthOrScopedBody(selectors: OAuthScope.Selector*)(
      auth: BodyContext[_] => UserModel => Fu[Result],
      scoped: Request[_] => UserModel => Fu[Result],
  ): Action[AnyContent] = AuthOrScopedBody(parse.anyContent)(selectors)(auth, scoped)

  protected def AuthOrScopedBody[A](parser: BodyParser[A])(selectors: Seq[OAuthScope.Selector])(
      auth: BodyContext[A] => UserModel => Fu[Result],
      scoped: Request[A] => UserModel => Fu[Result],
  ): Action[A] =
    Action.async(parser) { req =>
      if (HTTPRequest isOAuth req) ScopedBody(parser)(selectors)(scoped)(req)
      else AuthBody(parser)(auth)(req)
    }

  protected def Auth(f: Context => UserModel => Fu[Result]): Action[Unit] =
    Auth(parse.empty)(f)

  protected def Auth[A](parser: BodyParser[A])(f: Context => UserModel => Fu[Result]): Action[A] =
    Action.async(parser) { handleAuth(f, _) }

  private def handleAuth(f: Context => UserModel => Fu[Result], req: RequestHeader): Fu[Result] =
    withUser(req) { u =>
      makeCtx(req, u) flatMap { ctx =>
        ctx.me.fold(authenticationFailed(ctx))(f(ctx))
      }
    }

  protected def AuthBody(f: BodyContext[_] => UserModel => Fu[Result]): Action[AnyContent] =
    AuthBody(parse.anyContent)(f)

  protected def AuthBody[A](
      parser: BodyParser[A],
  )(f: BodyContext[A] => UserModel => Fu[Result]): Action[A] =
    Action.async(parser) { req =>
      withUser(req) { u =>
        makeCtx(req, u) flatMap { ctx =>
          ctx.me.fold(authenticationFailed(ctx))(f(ctx))
        }
      }
    }

  protected def Secure(perm: Permission.Selector)(
      f: Context => UserModel => Fu[Result],
  ): Action[AnyContent] =
    Secure(perm(Permission))(f)

  protected def Secure(perm: Permission)(
      f: Context => UserModel => Fu[Result],
  ): Action[AnyContent] =
    Secure(parse.anyContent)(perm)(f)

  protected def Secure[A](
      parser: BodyParser[A],
  )(perm: Permission)(f: Context => UserModel => Fu[Result]): Action[A] =
    Auth(parser) { implicit ctx => me =>
      if (hasSession && isGranted(perm)) f(ctx)(me) else authorizationFailed
    }

  protected def SecureBody[A](
      parser: BodyParser[A],
  )(perm: Permission)(f: BodyContext[A] => UserModel => Fu[Result]): Action[A] =
    AuthBody(parser) { implicit ctx => me =>
      if (hasSession && isGranted(perm)) f(ctx)(me) else authorizationFailed
    }

  protected def SecureBody(
      perm: Permission.Selector,
  )(f: BodyContext[_] => UserModel => Fu[Result]): Action[AnyContent] =
    SecureBody(parse.anyContent)(perm(Permission))(f)

  private def hasSession(implicit ctx: Context) = HTTPRequest.mobileBearer(ctx.req).isEmpty

  protected def Scoped[A](
      parser: BodyParser[A],
  )(selectors: Seq[OAuthScope.Selector])(f: RequestHeader => UserModel => Fu[Result]): Action[A] =
    Action.async(parser)(handleScoped(selectors)(f))

  protected def Scoped(
      selectors: OAuthScope.Selector*,
  )(f: RequestHeader => UserModel => Fu[Result]): Action[Unit] =
    Scoped(parse.empty)(selectors)(f)

  protected def ScopedBody[A](
      parser: BodyParser[A],
  )(selectors: Seq[OAuthScope.Selector])(f: Request[A] => UserModel => Fu[Result]): Action[A] =
    Action.async(parser)(handleScoped(selectors)(f))

  protected def ScopedBody(
      selectors: OAuthScope.Selector*,
  )(f: Request[_] => UserModel => Fu[Result]): Action[AnyContent] =
    ScopedBody(parse.anyContent)(selectors)(f)

  private def handleScoped[R <: RequestHeader](
      selectors: Seq[OAuthScope.Selector],
  )(f: R => UserModel => Fu[Result])(req: R): Fu[Result] = {
    val scopes = OAuthScope select selectors
    env.security.api.oauthScoped(req, scopes) flatMap {
      case Left(e) => oauthFailed(scopes, e).fuccess
      case Right(scoped) =>
        lila.mon.user.oauth.request(true).increment()
        f(req)(scoped.user) map OAuthServer.responseHeaders(scopes, scoped.scopes)
    }
  }

  private def oauthFailed(scopes: List[OAuthScope], e: OAuthServer.AuthError): Result = {
    lila.mon.user.oauth.request(false).increment()
    val available = e match {
      case OAuthServer.MissingScope(available) => available
      case _                                   => Nil
    }
    OAuthServer.responseHeaders(scopes, available) { Unauthorized(jsonError(e.message)) }
  }

  protected def Firewall[A <: Result](a: => Fu[A])(implicit ctx: Context): Fu[Result] =
    if (env.security.firewall accepts ctx.req) a
    else keyPages.blacklisted.fuccess

  protected def NoTor(res: => Fu[Result])(implicit ctx: Context) =
    if (env.security.tor isExitNode HTTPRequest.lastRemoteAddress(ctx.req))
      Unauthorized(views.html.auth.bits.tor()).fuccess
    else res

  protected def NoEngine[A <: Result](a: => Fu[A])(implicit ctx: Context): Fu[Result] =
    if (ctx.me.exists(_.marks.engine)) Forbidden(views.html.site.message.noEngine).fuccess else a

  protected def NoBooster[A <: Result](a: => Fu[A])(implicit ctx: Context): Fu[Result] =
    if (ctx.me.exists(_.marks.boost)) Forbidden(views.html.site.message.noBooster).fuccess else a

  protected def NoLame[A <: Result](a: => Fu[A])(implicit ctx: Context): Fu[Result] =
    NoEngine(NoBooster(a))

  protected def NoBot[A <: Result](a: => Fu[A])(implicit ctx: Context): Fu[Result] =
    if (ctx.me.exists(_.isBot)) Forbidden(views.html.site.message.noBot).fuccess else a

  protected def NoLameOrBot[A <: Result](a: => Fu[A])(implicit ctx: Context): Fu[Result] =
    NoLame(NoBot(a))

  protected def NoPlayban(a: => Fu[Result])(implicit ctx: Context): Fu[Result] =
    ctx.userId.??(env.playban.api.currentBan) flatMap {
      _.fold(a) { ban =>
        negotiate(
          html = keyPages.home(Results.Forbidden),
          json = fuccess {
            Forbidden(
              jsonError(
                lila.i18n.I18nKeys.bannedForXMinutes.pluralSameTxt(ban.remainingMinutes),
              ),
            ) as JSON
          },
        )
      }
    }

  protected def NoCurrentGame(a: => Fu[Result])(implicit ctx: Context): Fu[Result] =
    ctx.me.??(env.preloader.currentGameMyTurn) flatMap {
      _.fold(a) { current =>
        negotiate(
          html = keyPages.home(Results.Forbidden),
          json = fuccess {
            Forbidden(
              jsonError(
                lila.i18n.I18nKeys.alreadyPlayingX.txt(current.opponent),
              ),
            ) as JSON
          },
        )
      }
    }

  protected def NoPlaybanOrCurrent(a: => Fu[Result])(implicit ctx: Context): Fu[Result] =
    NoPlayban(NoCurrentGame(a))

  protected def JsonOk[A: Writes](fua: Fu[A]) =
    fua map { a =>
      Ok(Json toJson a) as JSON
    }
  protected def JsonOk[A: Writes](a: A): Result             = Ok(Json toJson a) as JSON
  protected def JsonFuOk[A: Writes](fua: Fu[A]): Fu[Result] = fua map { JsonOk(_) }

  protected def JsonOptionOk[A: Writes](fua: Fu[Option[A]]) =
    fua flatMap {
      _.fold(notFoundJson())(a => fuccess(Ok(Json toJson a) as JSON))
    }

  protected def FormResult[A](
      form: Form[A],
  )(op: A => Fu[Result])(implicit req: Request[_]): Fu[Result] =
    form
      .bindFromRequest()
      .fold(
        f => fuccess(BadRequest(f.errors mkString "\n")),
        op,
      )

  protected def FormFuResult[A, B: Writeable](
      form: Form[A],
  )(err: Form[A] => Fu[B])(op: A => Fu[Result])(implicit req: Request[_]) =
    form
      .bindFromRequest()
      .fold(
        f => err(f) dmap { BadRequest(_) },
        data => op(data),
      )

  protected def OptionOk[A, B: Writeable](
      fua: Fu[Option[A]],
  )(op: A => B)(implicit ctx: Context): Fu[Result] =
    OptionFuOk(fua) { a =>
      fuccess(op(a))
    }

  protected def OptionFuOk[A, B: Writeable](
      fua: Fu[Option[A]],
  )(op: A => Fu[B])(implicit ctx: Context) =
    fua flatMap { _.fold(notFound(ctx))(a => op(a) map { Ok(_) }) }

  protected def OptionFuRedirect[A](fua: Fu[Option[A]])(op: A => Fu[Call])(implicit ctx: Context) =
    fua flatMap {
      _.fold(notFound(ctx))(a =>
        op(a) map { b =>
          Redirect(b)
        },
      )
    }

  protected def OptionResult[A](fua: Fu[Option[A]])(op: A => Result)(implicit ctx: Context) =
    OptionFuResult(fua) { a =>
      fuccess(op(a))
    }

  protected def OptionFuResult[A](fua: Fu[Option[A]])(op: A => Fu[Result])(implicit ctx: Context) =
    fua flatMap { _.fold(notFound(ctx))(a => op(a)) }

  def notFound(implicit ctx: Context): Fu[Result] =
    negotiate(
      html =
        if (HTTPRequest isSynchronousHttp ctx.req) fuccess(renderNotFound(ctx))
        else fuccess(Results.NotFound("Resource not found")),
      json = notFoundJson("Resource not found"),
    )

  def jsonError[A: Writes](err: A): JsObject = Json.obj("error" -> err)

  def notFoundJsonSync(msg: String = "Not found"): Result = NotFound(jsonError(msg)) as JSON

  def notFoundJson(msg: String = "Not found"): Fu[Result] = fuccess(notFoundJsonSync(msg))

  def notForBotAccounts =
    BadRequest(
      jsonError("This API endpoint is not for Bot accounts."),
    )

  def ridiculousBackwardCompatibleJsonError(err: JsObject): JsObject =
    err ++ Json.obj("error" -> err)

  protected def isGranted(permission: Permission.Selector, user: UserModel): Boolean =
    Granter(permission(Permission))(user)

  protected def isGranted(permission: Permission.Selector)(implicit ctx: Context): Boolean =
    isGranted(permission(Permission))

  protected def isGranted(permission: Permission)(implicit ctx: Context): Boolean =
    ctx.me ?? Granter(permission)

  protected def authenticationFailed(implicit ctx: Context): Fu[Result] =
    negotiate(
      html = fuccess {
        val redirect = Redirect(routes.Auth.signup)
        uriAfterLogin(ctx.req).fold(redirect) { uri =>
          redirect withCookies env.lilaCookie.session(env.security.api.AccessUri, uri)
        }
      },
      json = env.lilaCookie
        .ensure(ctx.req) {
          Unauthorized(jsonError("Login required"))
        }
        .fuccess,
    )

  // a form post returns to the page it was sent from, a background request leaves the address alone
  private def uriAfterLogin(req: RequestHeader): Option[String] =
    if (HTTPRequest.isXhr(req) || !HTTPRequest.accepts(req).exists(_ contains "text/html")) none
    else if (HTTPRequest isSafe req) req.uri.some
    else HTTPRequest.referer(req) flatMap env.api.referrerRedirect.valid

  private val forbiddenJsonResult = Forbidden(jsonError("Authorization failed"))

  protected def authorizationFailed(implicit ctx: Context): Fu[Result] =
    negotiate(
      html = if (HTTPRequest isSynchronousHttp ctx.req) fuccess {
        Forbidden(views.html.site.message.authFailed)
      }
      else fuccess(Results.Forbidden("Authorization failed")),
      json = fuccess(forbiddenJsonResult),
    )

  protected def negotiate(html: => Fu[Result], json: => Fu[Result])(implicit
      req: RequestHeader,
  ): Fu[Result] =
    if (HTTPRequest.acceptsJson(req))
      json.dmap(_.withHeaders("Vary" -> "Accept").as(JSON))
    else html.dmap(_.withHeaders("Vary" -> "Accept"))

  private case class RequestUser(
      user: Option[UserModel],
      impersonatedBy: Option[UserModel],
      hasFingerPrint: Boolean,
      lang: Lang,
      isPage: Boolean,
  )

  // the token of the mobile app takes precedence over the session, and is never mixed with it
  private def withUser(req: RequestHeader)(f: RequestUser => Fu[Result]): Fu[Result] =
    if (HTTPRequest.mobileBearer(req).isDefined)
      env.security.api.mobileUser(req) flatMap {
        case Left(_: OAuthServer.MissingScope) => withSession(req)(f)
        case Left(e) => oauthFailed(List(OAuthScope.Web.Mobile), e).fuccess
        case Right(user) =>
          lila.mon.user.oauth.request(true).increment()
          f(RequestUser(user, none, hasFingerPrint = true, mobileLang(req, user), isPage = false))
      }
    else withSession(req)(f)

  private def withSession(req: RequestHeader)(f: RequestUser => Fu[Result]): Fu[Result] =
    CSRF(req) { sessionUser(req) flatMap f }

  private def sessionUser(req: RequestHeader): Fu[RequestUser] =
    restoreUser(req) map { case (d, impersonatedBy) =>
      RequestUser(
        d.map(_.user),
        impersonatedBy,
        hasFingerPrint = d.exists(_.hasFingerPrint),
        getAndSaveLang(req, d.map(_.user)),
        isPage = HTTPRequest isSynchronousHttp req,
      )
    }

  // ignores tokens: for the pages rendered outside of an action
  protected def reqToCtx(req: RequestHeader): Fu[HeaderContext] =
    sessionUser(req) flatMap { makeCtx(req, _) }

  private def makeCtx(req: RequestHeader, u: RequestUser): Fu[HeaderContext] = {
    val ctx = UserContext(req, u.user, u.impersonatedBy, u.lang)
    pageDataBuilder(ctx, u) dmap { Context(ctx, _) }
  }

  private def makeCtx[A](req: Request[A], u: RequestUser): Fu[BodyContext[A]] = {
    val ctx = UserContext(req, u.user, u.impersonatedBy, u.lang)
    pageDataBuilder(ctx, u) dmap { Context(ctx, _) }
  }

  private def mobileLang(req: RequestHeader, user: Option[UserModel]): Lang =
    req
      .getQueryString("lang")
      .flatMap(I18nLangPicker.byQuery)
      .orElse(I18nLangPicker.bestFromRequestHeaders(req))
      .getOrElse(I18nLangPicker(req, user.flatMap(_.lang)))

  private def getAndSaveLang(req: RequestHeader, user: Option[UserModel]): Lang = {
    val langToSave = I18nLangPicker(req, user.flatMap(_.lang))
    user.filter(_.lang.fold(true)(_ != langToSave.code)) foreach {
      env.user.repo.setLang(_, langToSave)
    }
    val queryLang = req.getQueryString("lang").flatMap(I18nLangPicker.byQuery)
    queryLang.getOrElse(langToSave)
  }

  private def pageDataBuilder(ctx: UserContext, u: RequestUser): Fu[PageData] = {
    val nonce = u.isPage option Nonce.random
    ctx.me.fold(fuccess(PageData.anon(ctx.req, nonce, blindMode(ctx)))) { me =>
      env.pref.api.getPref(me, ctx.req) zip {
        if (u.isPage) {
          env.user.lightUserApi preloadUser me
          env.team.api.nbRequests(me.id) zip
            env.challenge.api.countInFor.get(me.id) zip
            env.notifyM.api.unreadCount(Notifies(me.id)).dmap(_.value)
        } else
          fuccess {
            ((0, 0), 0)
          }
      } map {
        case (
              pref,
              ((teamNbRequests, nbChallenges), nbNotifications),
            ) =>
          PageData(
            teamNbRequests,
            nbChallenges,
            nbNotifications,
            pref,
            blindMode = blindMode(ctx),
            hasFingerprint = u.hasFingerPrint,
            nonce = nonce,
          )
      }
    }
  }

  protected def blindCookie(value: String)(implicit req: RequestHeader): Cookie =
    env.lilaCookie.cookie(
      env.api.config.accessibility.blindCookieName,
      value,
      maxAge = env.api.config.accessibility.blindCookieMaxAge.toSeconds.toInt.some,
      httpOnly = true.some,
    )

  // the cookie is only valid for one user, or for anons
  protected def keepBlindMode(userId: UserModel.ID)(result: Result)(implicit ctx: Context): Result =
    if (ctx.blind)
      result.withCookies(blindCookie(env.api.config.accessibility.hash(userId.some))(ctx.req))
    else result

  private def blindMode(implicit ctx: UserContext) =
    ctx.req.cookies.get(env.api.config.accessibility.blindCookieName) ?? { c =>
      c.value.nonEmpty && c.value == env.api.config.accessibility.hash
    }

  // user, impersonatedBy
  type RestoredUser = (Option[FingerPrintedUser], Option[UserModel])
  // for the public routes that are not refused to a bad token
  protected def optionalUser(req: RequestHeader): Fu[Option[UserModel]] =
    if (HTTPRequest isOAuth req)
      env.security.api.oauthScoped(req, Nil) dmap { _.toOption.map(_.user) }
    else restoreUser(req) dmap { _._1.map(_.user) }

  private def restoreUser(req: RequestHeader): Fu[RestoredUser] =
    env.security.api restoreUser req dmap {
      case Some(d) if !env.isProd =>
        d.copy(user =
          d.user
            .addRole(lila.security.Permission.Beta.dbKey),
        ).some
      case d => d
    } flatMap {
      case None => fuccess(None -> None)
      case Some(d) =>
        env.mod.impersonate.impersonating(d.user) map {
          _.fold[RestoredUser](d.some -> None) { impersonated =>
            FingerPrintedUser(impersonated, hasFingerPrint = true).some -> d.user.some
          }
        }
    }

  protected val csrfCheck           = env.security.csrfRequestHandler.check _
  protected val csrfForbiddenResult = Forbidden("Cross origin request forbidden").fuccess

  private def CSRF(req: RequestHeader)(f: => Fu[Result]): Fu[Result] =
    if (csrfCheck(req)) f else csrfForbiddenResult

  protected def XhrOrRedirectHome(res: => Fu[Result])(implicit ctx: Context) =
    if (HTTPRequest isXhr ctx.req) res
    else Redirect(routes.Lobby.home).fuccess

  protected def Reasonable(
      page: Int,
      max: Int = 40,
      errorPage: => Fu[Result] = BadRequest("resource too old").fuccess,
  )(result: => Fu[Result]): Fu[Result] =
    if (page < max && page > 0) result else errorPage

  // for the pages served by Reasonable with the same max: don't link to a page it refuses
  protected def reasonablePages[A](pag: Paginator[A], max: Int = 40): Paginator[A] =
    pag withMaxPage (max - 1)

  protected def NotForKids(f: => Fu[Result])(implicit ctx: Context) =
    if (ctx.kid) notFound else f

  protected def NotForBots(res: => Fu[Result])(implicit ctx: Context) =
    if (HTTPRequest isCrawler ctx.req) notFound else res

  protected def OnlyHumansAndFacebookOrTwitter(result: => Fu[Result])(implicit ctx: Context) =
    if (HTTPRequest isFacebookOrTwitterBot ctx.req) result
    else if (HTTPRequest isCrawler ctx.req) fuccess(NotFound)
    else result

  private val jsonGlobalErrorRenamer = {
    import play.api.libs.json._
    __.json update (
      (__ \ "global").json copyFrom (__ \ "").json.pick
    ) andThen (__ \ "").json.prune
  }

  protected def errorsAsJson(form: Form[_])(implicit lang: Lang): JsObject = {
    val json = JsObject(
      form.errors
        .groupBy(_.key)
        .view
        .mapValues { errors =>
          JsArray {
            errors.map { e =>
              JsString(lila.i18n.Translator.txt.literal(e.message, e.args, lang))
            }
          }
        }
        .toMap,
    )
    json validate jsonGlobalErrorRenamer getOrElse json
  }

  protected def jsonFormError(err: Form[_])(implicit lang: Lang) =
    fuccess(BadRequest(ridiculousBackwardCompatibleJsonError(errorsAsJson(err))))

  protected def jsonFormErrorDefaultLang(err: Form[_]) =
    jsonFormError(err)(lila.i18n.defaultLang)

  protected def jsonFormErrorFor(err: Form[_], req: RequestHeader, user: Option[UserModel]) =
    jsonFormError(err)(I18nLangPicker(req, user.flatMap(_.lang)))

  protected def newJsonFormError(err: Form[_])(implicit lang: Lang) =
    fuccess(BadRequest(errorsAsJson(err)))

  protected def pageHit(req: RequestHeader): Unit =
    if (HTTPRequest isHuman req) lila.mon.http.path(req.path).increment().unit

  protected def pageHit(implicit ctx: Context): Unit = pageHit(ctx.req)

  protected val noProxyBufferHeader = "X-Accel-Buffering" -> "no"
  protected val noProxyBuffer       = (res: Result) => res.withHeaders(noProxyBufferHeader)

  protected val notationContentType = "text/plain" // I guess, there is nothing better for shogi
  protected val ndJsonContentType   = "application/x-ndjson"
}
