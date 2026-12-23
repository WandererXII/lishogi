package views.html
package account

import controllers.routes

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._

object kid {

  def apply(u: lila.user.User, form: play.api.data.Form[_])(implicit
      ctx: Context,
  ) =
    account.layout(
      title = s"${u.username} - ${trans.kidMode.txt()}",
      active = "kid",
    ) {
      div(cls := "account box box-pad")(
        h1(trans.kidMode()),
        p(trans.kidModeExplanation()),
        br,
        br,
        br,
        postForm(cls := "form3", action := s"${routes.Account.kidPost}?v=${!u.kid}")(
          form3
            .passwordModified(form("passwd"), trans.password())(autofocus, autocomplete := "off"),
          form3.action(
            form3.submit(
              if (u.kid) trans.disableKidMode() else trans.enableKidMode(),
              klass = u.kid ?? "button-red",
            ),
          ),
        ),
        br,
        br,
        p(
          trans.inKidModeTheLishogiLogoGetsIconX(
            span(cls := "kiddo", title := trans.kidMode.txt())(":)"),
          ),
        ),
      )
    }
}
