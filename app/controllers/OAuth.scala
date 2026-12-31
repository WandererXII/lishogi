package controllers

import play.api.data.Form
import play.api.data.Forms._
import play.api.libs.json.Json
import play.api.mvc._
import views._

import cats.data.Validated
import scalatags.Text.all.stringFrag

import lila.api.Context
import lila.app._
import lila.common.HTTPRequest
import lila.i18n.{ I18nKeys => trans }
import lila.oauth.AccessTokenRequest
import lila.oauth.AuthorizationRequest
import lila.oauth.Protocol

final class OAuth(env: Env) extends LilaController(env) {

  private def reqToAuthorizationRequest(req: RequestHeader) =
    AuthorizationRequest.Raw(
      clientId = get("client_id", req),
      responseType = get("response_type", req),
      redirectUri = get("redirect_uri", req),
      state = get("state", req),
      codeChallenge = get("code_challenge", req),
      codeChallengeMethod = get("code_challenge_method", req),
      scope = get("scope", req),
    )

  private def withPrompt(f: AuthorizationRequest.Prompt => Fu[Result])(implicit ctx: Context) =
    reqToAuthorizationRequest(ctx.req).prompt match {
      case Validated.Valid(prompt) => f(prompt)
      case Validated.Invalid(error) =>
        BadRequest(
          html.site.message(trans.oauth.badAuthorizationRequest.txt())(
            stringFrag(error.description),
          ),
        ).fuccess
    }

  def authorize =
    Open { implicit ctx =>
      withPrompt { prompt =>
        prompt.validScopes match {
          case Validated.Invalid(error) =>
            BadRequest(
              html.site.message(trans.oauth.badAuthorizationRequest.txt())(
                stringFrag(error.description),
              ),
            ).fuccess
          case Validated.Valid(scopes) =>
            fuccess(
              ctx.me.fold(Redirect(routes.Auth.login.url, Map("referrer" -> List(ctx.req.uri)))) {
                me => Ok(html.oAuth.authorize(prompt, scopes, me))
              },
            )
        }
      }
    }

  def authorizeApply =
    Auth { implicit ctx => me =>
      withPrompt { prompt =>
        prompt.authorize(me) match {
          case Validated.Valid(authorized) =>
            env.oAuth.authorizationApi.create(authorized) map { code =>
              Redirect(authorized.redirectUrl(code))
            }
          case Validated.Invalid(error) =>
            Redirect(prompt.redirectUri.error(error, prompt.state)).fuccess
        }
      }
    }

  private val accessTokenRequestForm = Form(
    mapping(
      "grant_type"    -> optional(text),
      "code"          -> optional(text),
      "code_verifier" -> optional(text),
      "redirect_uri"  -> optional(text),
      "client_id"     -> optional(text),
    )(AccessTokenRequest.Raw.apply)(AccessTokenRequest.Raw.unapply),
  )

  def tokenApply =
    Action.async(parse.form(accessTokenRequestForm)) { implicit req =>
      env.security.rateLimits.oAuthToken(req) {
        req.body.prepare match {
          case Validated.Valid(prepared) =>
            env.oAuth.authorizationApi.consume(prepared) flatMap {
              case Validated.Valid(granted) =>
                env.oAuth.tokenApi.create(granted) map {
                  case lila.oauth.AccessToken.WithPlain(token, plain) =>
                    Ok(
                      Json
                        .obj(
                          "token_type"   -> "Bearer",
                          "access_token" -> plain.secret,
                        )
                        .add("expires_in" -> token.expires.map(_.getSeconds - nowSeconds)),
                    )
                }
              case Validated.Invalid(err) => BadRequest(err.toJson).fuccess
            }
          case Validated.Invalid(err) => BadRequest(err.toJson).fuccess
        }
      }(rateLimitedFu)
    }

  def tokenRevoke =
    Scoped() { implicit req => _ =>
      HTTPRequest.bearer(req) ?? { token =>
        env.oAuth.tokenApi.revoke(token) inject NoContent
      }
    }

  private val revokeClientForm = Form(single("origin" -> text))

  def revokeClient =
    AuthBody { implicit ctx => me =>
      implicit def body = ctx.body
      revokeClientForm
        .bindFromRequest()
        .fold(
          _ => BadRequest.fuccess,
          origin =>
            env.oAuth.tokenApi.revokeByClientOrigin(origin, me) >>
              (origin == Protocol.RedirectUri.mobileApp).??(env.push.unregisterDevices(me)) inject
              NoContent,
        )
    }
}
