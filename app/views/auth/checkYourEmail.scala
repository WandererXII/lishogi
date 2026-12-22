package views.html.auth

import controllers.routes
import play.api.data.Form

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._

object checkYourEmail {

  def apply(
      userEmail: Option[lila.security.EmailConfirm.UserEmail],
      form: Option[Form[_]] = None,
  )(implicit ctx: Context) =
    views.html.base.layout(
      title = trans.checkYourEmail.txt(),
      moreCss = cssTag("misc.email-confirm"),
    ) {
      main(
        cls := s"page-small box box-pad email-confirm ${if (form.exists(_.hasErrors)) "error"
          else "anim"}",
      )(
        h1(cls := "is-green text", dataIcon := Icons.correct)(trans.checkYourEmail()),
        p(trans.weHaveSentYouAnEmailClickTheLink()),
        h2(trans.notReceivingIt()),
        ol(
          li(h3(trans.ifYouDoNotSeeTheEmailCheckOtherPlaces())),
          userEmail.map(_.email).map { email =>
            li(
              h3(trans.makeSureEmailIsCorrect()),
              br,
              br,
              postForm(action := routes.Auth.fixEmail)(
                input(
                  id  := "new-email",
                  tpe := "email",
                  required,
                  name         := "email",
                  value        := form.flatMap(_("email").value).getOrElse(email.value),
                  data.current := email.value,
                  data.error   := trans.`error.email_different`.txt(),
                ),
                embedJsUnsafe("""
var email = document.getElementById("new-email");
function checkEmail() {
email.setCustomValidity(email.value === email.dataset.current ? email.dataset.error : "");
}
checkEmail();
email.addEventListener("input", checkEmail);"""),
                submitButton(cls := "button")(trans.changeIt()),
                form.map { f =>
                  errMsg(f("email"))
                },
              ),
            )
          },
          li(
            h3(trans.waitUpToFiveMinutes()),
            br,
            trans.emailMayTakeAWhile(),
          ),
          li(
            h3(trans.stillNotGettingIt()),
            br,
            trans.didYouMakeSureEmailIsCorrect(),
            br,
            trans.didYouWaitFiveMinutes(),
            br,
            trans.ifSoX(
              a(href := routes.Account.emailConfirmHelp)(trans.proceedToHelpPage()),
            ),
          ),
        ),
      )
    }
}
