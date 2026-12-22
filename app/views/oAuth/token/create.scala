package views.html.oAuth.token

import controllers.routes
import play.api.data.Form

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._

object create {

  def apply(
      form: Form[lila.oauth.OAuthTokenForm.Data],
      me: lila.user.User,
  )(implicit ctx: Context) = {

    val title = "New personal API access token"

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
            "Personal access tokens function like ordinary Lishogi OAuth access tokens. ",
            "They can be used to authenticate to the API with an \"Authorization: Bearer\" header.",
          ),
          form3.group(
            form("description"),
            raw("Token description"),
            help = raw("For you to remember what this token is for").some,
          )(form3.input(_)),
          br,
          br,
          h2("Scopes define the access for personal tokens:"),
          div(cls := "scopes")(
            lila.oauth.OAuthScope.allButWeb.map { scope =>
              val disabledReason =
                if (me.noBot && scope == lila.oauth.OAuthScope.Bot.Play && me.count.game > 0)
                  "You already have played games!".some
                else if (me.isBot && scope == lila.oauth.OAuthScope.Board.Play)
                  "Bot accounts can't use the Board API".some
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
                  scope.name,
                ),
              )
            },
          ),
          form3.actions(
            a(href := routes.OAuthToken.index)("Cancel"),
            form3.submit(trans.apply()),
          ),
          br,
          div {
            val url =
              s"${netBaseUrl}${routes.OAuthToken.create}?scopes[]=challenge:write&scopes[]=preference:read&description=Prefilled+token+example"
            frag(
              h2("Note for the attention of developers only:"),
              p(
                "It is possible to pre-fill this form by tweaking the query parameters of the URL.",
                br,
                "For example: ",
                a(href := url)(url),
                br,
                "ticks the challenge:write and preference:read permissions, and sets the token description.",
                br,
                "The permission codes can be found in the HTML code of the form.",
                br,
                "Giving these pre-filled URLs to your users will help them get the right token permissions.",
              ),
            )
          },
        ),
      ),
    )
  }
}
