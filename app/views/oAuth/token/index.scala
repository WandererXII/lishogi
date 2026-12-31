package views.html.oAuth.token

import controllers.routes

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._

object index {

  import trans.oauth._

  def apply(tokens: List[lila.oauth.AccessToken], created: Option[lila.common.Bearer] = None)(
      implicit ctx: Context,
  ) = {

    val title = personalApiAccessTokens.txt()

    views.html.account.layout(title = title, active = "oauth.token")(
      div(cls := "account oauth box")(
        div(cls := "box__top")(
          h1(title),
          st.form(cls := "box__top__actions", action := routes.OAuthToken.create)(
            submitButton(
              cls      := "button button-green text",
              dataIcon := Icons.createNew,
            )(newAccessToken()),
          ),
        ),
        p(cls := "box__pad")(
          withoutAuthorizationCodeFlow(),
          br,
          br,
          insteadX(a(href := routes.OAuthToken.create)(generatePersonalToken())),
          br,
          br,
          guardTokensCarefully(),
          br,
          br,
          exampleXAndDocumentationY(
            a(
              href := "https://github.com/lichess-org/api/tree/master/example/oauth-personal-token",
            )(
              personalTokenAppExample(),
            ),
            a(href := routes.Api.index)(apiDocumentation()),
          ),
        ),
        created.map { plain =>
          div(cls := "box__pad brand")(
            iconTag(Icons.correct)(cls := "is-green"),
            div(
              p(copyTokenNow()),
              code(plain.secret),
            ),
          )
        },
        table(cls := "slist slist-pad")(
          tokens.map { t =>
            tr(
              td(
                strong(t.description | unnamedToken.txt()),
                br,
                em(views.html.oAuth.bits.scopeNames(t.scopes)),
              ),
              td(cls := "date")(
                t.createdAt.map { created =>
                  frag(createdX(momentFromNow(created)), br)
                },
                t.usedAt.map { used =>
                  trans.lastUsedX(momentFromNow(used))
                },
              ),
              td(cls := "action")(
                postForm(action := routes.OAuthToken.delete(t.id.value))(
                  submitButton(
                    cls      := "button button-red button-empty confirm",
                    st.title := deleteToken.txt(),
                  )(trans.delete()),
                ),
              ),
            )
          },
        ),
      ),
    )
  }
}
