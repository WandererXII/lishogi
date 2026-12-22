package views.html
package account

import controllers.routes
import play.api.data.Form

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._

object reopen {

  def form(form: Form[_], captcha: lila.common.Captcha, error: Option[String] = None)(implicit
      ctx: Context,
  ) =
    views.html.base.layout(
      title = trans.reopenYourAccount.txt(),
      moreCss = cssTag("user.auth"),
      moreJs = captchaTag,
    ) {
      main(cls := "page-small box box-pad")(
        h1(trans.reopenYourAccount()),
        p(trans.reopenAccountIntro()),
        p(trans.reopenAccountConditions()),
        hr,
        p(trans.reopenAccountCaptcha()),
        postForm(cls := "form3", action := routes.Account.reopenApply)(
          error.map { err =>
            p(cls := "error")(strong(err))
          },
          form3.group(form("username"), trans.username())(form3.input(_)(autofocus)),
          form3
            .group(
              form("email"),
              trans.email(),
              help = trans.emailOfTheAccount().some,
            )(
              form3.input(_, typ = "email"),
            ),
          views.html.base.captcha(form, captcha),
          form3.action(form3.submit(trans.emailMeALink())),
        ),
      )
    }

  def sent(implicit ctx: Context) =
    views.html.base.layout(
      title = trans.reopenYourAccount.txt(),
    ) {
      main(cls := "page-small box box-pad")(
        h1(cls := "is-green text", dataIcon := Icons.correct)(trans.checkYourEmail()),
        p(trans.ifYourEmailMatchesWeHaveSentYouALink()),
        p(trans.ifYouDoNotSeeTheEmailCheckOtherPlaces()),
      )
    }
}
