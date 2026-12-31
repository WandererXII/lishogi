package views.html
package account

import controllers.routes

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._

object close {

  import trans.settings._

  def apply(
      u: lila.user.User,
      form: play.api.data.Form[_],
      patron: Option[lila.plan.Patron],
  )(implicit ctx: Context) =
    account.layout(
      title = s"${u.username} - ${closeAccount.txt()}",
      active = "close",
    ) {
      div(cls := "account box box-pad")(
        h1(dataIcon := Icons.error, cls := "text")(closeAccount()),
        patron.map { p =>
          frag(
            p.payPal.exists(_.renew) option
              subscriptionWarning("PayPal", "https://www.paypal.com/myaccount/autopay/"),
            p.isPatreon option
              subscriptionWarning("Patreon", "https://www.patreon.com/settings/memberships"),
          )
        },
        postForm(cls := "form3", action := routes.Account.closeConfirm)(
          div(cls := "form-group")(closeAccountExplanation()),
          div(cls := "form-group")(cantOpenSimilarAccount()),
          form3
            .passwordModified(form("passwd"), trans.password())(autofocus, autocomplete := "off"),
          form3.actions(
            frag(
              a(href := routes.User.show(u.username))(changedMindDoNotCloseAccount()),
              form3.submit(
                closeAccount(),
                icon = Icons.error.some,
                confirm = closingIsDefinitive.txt().some,
                klass = "button-red",
              ),
            ),
          ),
        ),
      )
    }

  private def subscriptionWarning(service: String, url: String)(implicit ctx: Context) =
    div(cls := "subscription-warning")(
      p(dataIcon := Icons.warning, cls := "text")(activeSubscriptionWarning(service)),
      a(href := url, target := "_blank", rel := "noopener")(manageAutomaticPayments(service)),
    )
}
