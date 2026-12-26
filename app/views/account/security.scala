package views.html
package account

import controllers.routes
import play.api.i18n.Lang

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._

object security {

  def apply(
      u: lila.user.User,
      sessions: List[lila.security.UserSession],
      curSessionId: String,
      clients: List[lila.oauth.AccessTokenApi.Client],
      personalAccessTokens: Int,
  )(implicit
      ctx: Context,
  ) =
    account.layout(title = s"${u.username} - ${trans.security.txt()}", active = "security") {
      div(cls := "account security")(
        div(cls := "box")(
          h1(trans.security()),
          div(cls := "box__pad")(
            p(
              trans.loggedInDevicesX(
                a(href := routes.Account.email)(trans.checkYourRecoveryEmail()),
                a(href := routes.Account.passwd)(trans.changeYourPassword()),
              ),
            ),
            sessions.sizeIs > 1 option div(
              trans.alternativelyYouCanX(
                postForm(cls := "revoke-all", action := routes.Account.signout("all"))(
                  submitButton(cls := "button button-empty button-red confirm")(
                    trans.revokeAllSessions(),
                  ),
                ),
              ),
            ),
          ),
          table(sessions, curSessionId.some, clients, personalAccessTokens),
        ),
      )
    }

  def table(
      sessions: List[lila.security.UserSession],
      curSessionId: Option[String],
      clients: List[lila.oauth.AccessTokenApi.Client],
      personalAccessTokens: Int,
  )(implicit lang: Lang) =
    st.table(cls := "slist slist-pad")(
      sessions.map { s =>
        tr(
          td(cls := "icon")(
            span(
              cls := curSessionId.map { cur =>
                s"is-${if (cur == s.id) "gold" else "green"}"
              },
              dataIcon := Icons.desktop,
            ),
          ),
          td(cls := "info")(
            span(cls := "ip")(s.ip.value),
            p(cls := "ua")(s.ua),
            s.date.map { date =>
              p(cls := "date")(
                momentFromNow(date),
                curSessionId has s.id option span(cls := "current")(
                  s"[${trans.currentSession.txt()}]",
                ),
              )
            },
          ),
          curSessionId.map { cur =>
            td(
              s.id != cur option
                postForm(action := routes.Account.signout(s.id))(
                  submitButton(
                    cls      := "button button-red",
                    title    := trans.logOut.txt(),
                    dataIcon := Icons.cancel,
                  ),
                ),
            )
          },
        )
      },
      clients map { client =>
        tr(
          td(cls := "icon")(span(cls := "is-green", dataIcon := Icons.person)),
          td(cls := "info")(
            strong(client.origin),
            p(cls := "ua")(
              if (client.scopes.nonEmpty)
                trans.thirdPartyAppPermissionsX(client.scopes.map(_.name).mkString(", "))
              else trans.thirdPartyAppPublicData(),
            ),
            client.usedAt map { usedAt =>
              p(cls := "date")(trans.lastUsedX(momentFromNow(usedAt)))
            },
          ),
          td(
            postForm(action := routes.OAuth.revokeClient)(
              input(tpe := "hidden", name := "origin", value := client.origin),
              submitButton(
                cls      := "button button-red",
                title    := trans.revoke.txt(),
                dataIcon := Icons.cancel,
              ),
            ),
          ),
        )
      },
      (personalAccessTokens > 0) option tr(
        td(cls := "icon")(span(cls := "is-green", dataIcon := Icons.tools)),
        td(cls := "info")(
          strong("Personal access tokens"),
          " can be used to access your account. Revoke any that you do not recognize.",
        ),
        td(
          a(
            href     := routes.OAuthToken.index,
            cls      := "button",
            title    := "API access tokens",
            dataIcon := Icons.patron,
          ),
        ),
      ),
    )
}
