package views.html.oAuth.token

import controllers.routes
import play.api.data.Form

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._

object create {

  import trans.oauth._

  def apply(
      form: Form[lila.oauth.OAuthTokenForm.Data],
      me: lila.user.User,
  )(implicit ctx: Context) = {

    val title = newPersonalToken.txt()

    // form.value is empty after a failed binding
    val selectedScopes = {
      val field = form("scopes")
      field.indexes.flatMap(i => field(s"[$i]").value).toSet
    }

    views.html.account.layout(title = title, active = "oauth.token")(
      div(cls := "account oauth box box-pad")(
        h1(title),
        postForm(cls := "form3", action := routes.OAuthToken.create)(
          div(cls := "form-group")(
            personalTokensHelpX(code("Authorization: Bearer")),
          ),
          form3.group(
            form("description"),
            tokenDescription(),
            help = tokenDescriptionHelp().some,
          )(form3.input(_)),
          br,
          br,
          h2(scopesHeading()),
          div(cls := "scopes")(
            lila.oauth.OAuthScope.allButWeb.map { scope =>
              val disabledReason =
                if (me.noBot && scope == lila.oauth.OAuthScope.Bot.Play && me.count.game > 0)
                  alreadyPlayedGames.txt().some
                else if (me.isBot && scope == lila.oauth.OAuthScope.Board.Play)
                  botsCannotUseBoardApi.txt().some
                else none
              val id = s"oauth-scope-${scope.key.replace(":", "_")}"
              div(
                span(
                  form3.cmnToggle(
                    id,
                    s"${form("scopes").name}[]",
                    value = scope.key,
                    checked = selectedScopes(scope.key),
                    disabled = disabledReason.isDefined,
                  ),
                ),
                label(`for` := id, st.title := disabledReason)(
                  views.html.oAuth.bits.scopeName(scope),
                ),
              )
            },
          ),
          form3.actions(
            a(href := routes.OAuthToken.index)(trans.cancel()),
            form3.submit(trans.apply()),
          ),
          br,
          div {
            val url =
              s"${netBaseUrl}${routes.OAuthToken.create}?scopes[]=challenge:write&scopes[]=preference:read&description=Prefilled+token+example"
            frag(
              h2(forDevelopersOnly()),
              p(
                prefillForm(),
                br,
                forExampleX(a(href := url)(url)),
                br,
                prefillResultXY(code("challenge:write"), code("preference:read")),
                br,
                permissionCodes(),
                br,
                prefillBenefit(),
              ),
            )
          },
        ),
      ),
    )
  }
}
