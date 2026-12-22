package views.html
package account

import controllers.routes
import play.api.data.Form

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.security.EmailConfirm.Help._

object emailConfirmHelp {

  def apply(form: Form[_], status: Option[Status])(implicit ctx: Context) =
    views.html.base.layout(
      title = trans.emailConfirmHelp.txt(),
      moreCss = cssTag("misc.email-confirm"),
    )(
      frag(
        main(cls := "page-small box box-pad email-confirm-help")(
          h1(trans.emailConfirmHelp()),
          p(trans.didNotReceiveConfirmation()),
          st.form(cls := "form3", action := routes.Account.emailConfirmHelp, method := "get")(
            form3.split(
              form3.group(
                form("username"),
                trans.username(),
                help = trans.whatUsernameDidYouCreate().some,
              )(form3.input(_)),
              div(cls := "form-group")(
                form3.submit(trans.apply()),
              ),
            ),
          ),
          div(cls := "replies")(
            status map {
              case NoSuchUser(name) =>
                frag(
                  p(trans.noUserByNameX(strong(name))),
                  p(trans.youCanUseItToX(a(href := routes.Auth.signup)(trans.createNewAccount()))),
                )
              case EmailSent(name, email) =>
                frag(
                  p(trans.emailSentToX(email.conceal)),
                  p(
                    trans.emailTakesTime(),
                    br,
                    strong(trans.waitTenMinutes()),
                  ),
                  p(trans.checkSpamFolder()),
                  p(trans.sendUsThisEmail()),
                  hr,
                  p(i(s"Hello, please confirm my account: $name")),
                  hr,
                  p(trans.copyAndSendToX(contactEmail)),
                  p(trans.weWillComeBackToYou()),
                )
              case Confirmed(name) =>
                frag(
                  p(trans.userXIsConfirmed(strong(name))),
                  p(trans.youCanX(a(href := routes.Auth.login)(trans.loginRightNowAsX(name)))),
                  p(trans.noConfirmationNeeded()),
                )
              case Closed(name) =>
                frag(
                  p(trans.accountXIsClosed(strong(name))),
                )
              case NoEmail(name) =>
                frag(
                  p(trans.accountXHasNoEmail(strong(name))),
                  p(trans.visitTheX(a(href := routes.Main.contact)(trans.contactPage()))),
                )
            },
          ),
        ),
      ),
    )
}
