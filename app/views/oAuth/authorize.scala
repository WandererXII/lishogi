package views.html
package oAuth

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.oauth.AuthorizationRequest
import lila.oauth.OAuthScope
import lila.user.User

object authorize {
  def apply(prompt: AuthorizationRequest.Prompt, scopes: List[OAuthScope], me: User)(implicit
      ctx: Context,
  ) =
    views.html.base.layout(
      title = "Authorization",
      moreCss = cssTag("user.oauth"),
      moreJs = jsTag("user.oauth-authorize"),
    ) {
      main(cls := "oauth box box-pad")(
        h1(dataIcon := Icons.lock, cls := "text")(
          if (prompt.isMobileApp) "Sign in to the Lishogi app" else "Authorize third party",
        ),
        postForm(
          if (prompt.isMobileApp) mobileApp(me) else thirdParty(prompt, scopes, me),
          form3.actions(
            a(href := prompt.cancelUrl)("Cancel"),
            submitButton(cls := "button", disabled := true, id := "oauth-authorize")("Authorize"),
          ),
        ),
      )
    }

  private def mobileApp(me: User) =
    frag(
      p("The Lishogi app will be signed in as ", strong(me.username), "."),
      p(cls := "warning")(
        "Only continue if you just tapped Sign in or Register in the Lishogi app.",
      ),
    )

  private def thirdParty(
      prompt: AuthorizationRequest.Prompt,
      scopes: List[OAuthScope],
      me: User,
  ) =
    frag(
      p(
        strong(code(prompt.redirectUri.clientOrigin)),
        " wants to access your ",
        strong(me.username),
        " account:",
      ),
      if (scopes.isEmpty) ul(li("Only public data"))
      else
        ul(
          scopes map { scope =>
            li(scope.name)
          },
        ),
      p(cls := "warning")(
        "Not owned or operated by lishogi.org",
      ),
      p(
        "This prompt will redirect to ",
        code(
          prompt.redirectUri.withoutQuery,
        ),
      ),
    )
}
