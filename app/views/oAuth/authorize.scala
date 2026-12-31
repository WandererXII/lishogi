package views.html
package oAuth

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.oauth.AuthorizationRequest
import lila.oauth.OAuthScope
import lila.user.User

object authorize {

  import trans.oauth.{ authorize => authorizeVerb, _ }

  def apply(prompt: AuthorizationRequest.Prompt, scopes: List[OAuthScope], me: User)(implicit
      ctx: Context,
  ) =
    views.html.base.layout(
      title = authorization.txt(),
      moreCss = cssTag("user.oauth"),
      moreJs = jsTag("user.oauth-authorize"),
    ) {
      main(cls := "oauth box box-pad")(
        h1(dataIcon := Icons.lock, cls := "text")(
          if (prompt.isMobileApp) signInToApp() else authorizeThirdParty(),
        ),
        postForm(
          if (prompt.isMobileApp) mobileApp(me) else thirdParty(prompt, scopes, me),
          form3.actions(
            a(href := prompt.cancelUrl)(trans.cancel()),
            submitButton(cls := "button", disabled := true, id := "oauth-authorize")(
              authorizeVerb(),
            ),
          ),
        ),
      )
    }

  private def mobileApp(me: User)(implicit ctx: Context) =
    frag(
      p(appSignedInAsX(strong(me.username))),
      p(cls := "warning")(appSignInWarning()),
    )

  private def thirdParty(
      prompt: AuthorizationRequest.Prompt,
      scopes: List[OAuthScope],
      me: User,
  )(implicit ctx: Context) =
    frag(
      p(
        xWantsToAccessAccountY(
          strong(code(prompt.redirectUri.clientOrigin)),
          strong(me.username),
        ),
      ),
      if (scopes.isEmpty) ul(li(onlyPublicData()))
      else
        ul(
          scopes map { scope =>
            li(bits.scopeName(scope))
          },
        ),
      p(cls := "warning")(notOperatedByLishogi()),
      p(
        redirectToX(code(prompt.redirectUri.withoutQuery)),
      ),
    )
}
