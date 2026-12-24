package views.html.plan

import controllers.routes

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._

object thanks {

  import trans.patron._

  def apply(patron: Option[lila.plan.Patron])(implicit ctx: Context) =
    views.html.base.layout(
      moreCss = cssTag("misc.page"),
      title = thankYou.txt(),
    ) {
      main(cls := "page box box-pad")(
        h1(cls := "text", dataIcon := Icons.patron)(thankYou()),
        div(cls := "body")(
          p(tyvm()),
          p(transactionCompleted()),
          patron.map { pat =>
            if (pat.payPal.exists(_.renew) && !pat.isLifetime) ctx.me.fold(emptyFrag) { me =>
              p(
                permanentPatron(),
                br,
                a(href := routes.User.show(me.username))(checkOutProfile()),
              )
            }
            else {
              frag(
                if (pat.isLifetime)
                  p(
                    nowLifetime(),
                    br,
                    ctx.me.map { me =>
                      a(href := routes.User.show(me.username))(checkOutProfile())
                    },
                  )
                else
                  frag(
                    p(
                      nowOneMonth(),
                      br,
                      ctx.me.map { me =>
                        a(href := routes.User.show(me.username))(checkOutProfile())
                      },
                    ),
                    p(downgradeNextMonth()),
                  ),
              )
            }
          },
        ),
      )
    }
}
