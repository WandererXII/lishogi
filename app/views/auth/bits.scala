package views.html
package auth

import controllers.routes
import play.api.data.Field
import play.api.data.Form

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.user.User

object bits {

  def withReferrer(call: play.api.mvc.Call, referrer: Option[String]): String =
    s"$call${referrer.??(ref => s"?referrer=${urlencode(ref)}")}"

  def formFields(username: Field, password: Field, emailOption: Option[Field], register: Boolean)(
      implicit ctx: Context,
  ) =
    frag(
      form3.group(username, if (register) trans.username() else trans.usernameOrEmail()) { f =>
        frag(
          form3.input(f)(autofocus, required, autocomplete := "username"),
          p(cls := "error username-exists none")(trans.usernameAlreadyUsed()),
        )
      },
      form3.passwordModified(password, trans.password())(
        autocomplete := (if (register) "new-password" else "current-password"),
      ),
      emailOption.map { email =>
        form3.group(
          email,
          trans.email(),
          help = trans.emailUsage().some,
        )(
          form3.input(_, typ = "email")(required),
        )
      },
    )

  def passwordReset(form: Form[_], captcha: lila.common.Captcha, failed: Boolean = false)(implicit
      ctx: Context,
  ) =
    views.html.base.layout(
      title = trans.passwordReset.txt(),
      moreCss = cssTag("user.auth"),
      moreJs = captchaTag,
    ) {
      main(cls := "auth auth-signup box box-pad")(
        h1(
          failed option span(cls := "is-red", dataIcon := Icons.cancel),
          trans.passwordReset(),
        ),
        postForm(cls := "form3", action := routes.Auth.passwordResetApply)(
          form3.group(form("email"), trans.email())(form3.input(_, typ = "email")(autofocus)),
          views.html.base.captcha(form, captcha),
          form3.action(form3.submit(trans.emailMeALink())),
        ),
      )
    }

  def passwordResetSent(implicit ctx: Context) =
    views.html.base.layout(
      title = trans.passwordReset.txt(),
    ) {
      main(cls := "box box-pad")(
        h1(cls := "is-green text", dataIcon := Icons.correct)(trans.checkYourEmail()),
        p(trans.ifYourEmailMatchesWeHaveSentYouALink()),
        p(trans.ifYouDoNotSeeTheEmailCheckOtherPlaces()),
      )
    }

  def passwordResetConfirm(u: User, token: String, form: Form[_], failed: Boolean = false)(implicit
      ctx: Context,
  ) =
    views.html.base.layout(
      title = s"${u.username} - ${trans.changePassword.txt()}",
      moreCss = cssTag("misc.form3"),
    ) {
      main(cls := "box box-pad")(
        (if (failed) h1(cls := "is-red text", dataIcon := Icons.cancel) else h1) (
          showUsername(u, withOnline = false),
          " - ",
          trans.changePassword(),
        ),
        postForm(cls := "form3", action := routes.Auth.passwordResetConfirmApply(token))(
          form3.passwordModified(form("newPasswd1"), trans.newPassword())(
            autofocus,
            autocomplete := "new-password",
          ),
          form3.passwordModified(form("newPasswd2"), trans.newPasswordAgain())(
            autocomplete := "new-password",
          ),
          form3.globalError(form),
          form3.action(form3.submit(trans.changePassword())),
        ),
      )
    }

  def magicLink(form: Form[_], captcha: lila.common.Captcha, failed: Boolean = false)(implicit
      ctx: Context,
  ) =
    views.html.base.layout(
      title = trans.loginByEmail.txt(),
      moreCss = cssTag("user.auth"),
      moreJs = captchaTag,
    ) {
      main(cls := "auth auth-signup box box-pad")(
        h1(
          failed option span(cls := "is-red", dataIcon := Icons.cancel),
          trans.loginByEmail(),
        ),
        p(trans.magicLinkExplanation()),
        postForm(cls := "form3", action := routes.Auth.magicLinkApply)(
          form3.group(form("email"), trans.email())(
            form3.input(_, typ = "email")(autofocus, autocomplete := "email"),
          ),
          views.html.base.captcha(form, captcha),
          form3.action(form3.submit(trans.emailMeALink())),
        ),
      )
    }

  def magicLinkSent(implicit ctx: Context) =
    views.html.base.layout(
      title = trans.loginByEmail.txt(),
    ) {
      main(cls := "box box-pad")(
        h1(cls := "is-green text", dataIcon := Icons.correct)(trans.checkYourEmail()),
        p(trans.ifYourEmailMatchesWeHaveSentYouALink()),
        p(trans.ifYouDoNotSeeTheEmailCheckOtherPlaces()),
      )
    }

  def checkYourEmailBanner(userEmail: lila.security.EmailConfirm.UserEmail)(implicit
      ctx: Context,
  ) =
    frag(
      styleTag("""
body { margin-top: 45px; }
#email-confirm {
  height: 40px;
  background: #3893E8;
  color: #fff!important;
  font-size: 1.3em;
  display: flex;
  flex-flow: row nowrap;
  justify-content: center;
  align-items: center;
  border-bottom: 1px solid #666;
  box-shadow: 0 5px 6px rgba(0, 0, 0, 0.3);
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  z-index: 107;
}
#email-confirm a {
  color: #fff!important;
  text-decoration: underline;
  margin-left: 1em;
}
"""),
      div(id := "email-confirm")(
        trans.almostThereX(userEmail.username, userEmail.email.conceal),
        a(href := routes.Auth.checkYourEmail)(trans.clickHereForHelp()),
      ),
    )

  def tor()(implicit ctx: Context) =
    views.html.base.layout(
      title = trans.torExitNode.txt(),
    ) {
      main(cls := "box box-pad")(
        h1(cls := "text", dataIcon := Icons.warning)(trans.oops()),
        p(trans.torCannotSignup()),
        p(trans.torPlayAnonymously()),
      )
    }
}
