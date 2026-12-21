package controllers

import scala.concurrent.duration._

import play.api.mvc._
import views._

import lila.api.Context
import lila.app._

final class Plan(env: Env)(implicit system: akka.actor.ActorSystem) extends LilaController(env) {

  private val logger = lila.log("plan")

  def index =
    Open { implicit ctx =>
      pageHit
      ctx.me.fold(indexAnon) { me =>
        import lila.plan.PlanApi.SyncResult._
        env.plan.api.sync(me) flatMap {
          case ReloadUser     => Redirect(routes.Plan.index).fuccess
          case Synced(patron) => renderIndex(patron)
        }
      }
    }

  def list =
    Open { implicit ctx =>
      ctx.me.fold(Redirect(routes.Plan.index).fuccess) { me =>
        import lila.plan.PlanApi.SyncResult._
        env.plan.api.sync(me) flatMap {
          case ReloadUser      => Redirect(routes.Plan.list).fuccess
          case Synced(Some(_)) => renderIndex(patron = none)
          case _               => Redirect(routes.Plan.index).fuccess
        }
      }
    }

  private def indexAnon(implicit ctx: Context) = renderIndex(patron = none)

  private def renderIndex(patron: Option[lila.plan.Patron])(implicit
      ctx: Context,
  ): Fu[Result] =
    for {
      recentIds <- env.plan.api.recentChargeUserIds
      bestIds   <- env.plan.api.topPatronUserIds
      _         <- env.user.lightUserApi preloadMany { recentIds ::: bestIds }
    } yield Ok(
      html.plan.index(
        patron = patron,
        recentIds = recentIds,
        bestIds = bestIds,
      ),
    )

  def features =
    Open { implicit ctx =>
      pageHit
      env.game.cached.nbTotal map { nbGames =>
        html.plan.features(nbGames)
      }
    }

  def thanks =
    Open { implicit ctx =>
      // wait for the payment data from paypal
      lila.common.Future.delay(2.seconds) {
        ctx.me ?? env.plan.api.userPatron map { patron =>
          Ok(html.plan.thanks(patron))
        }
      }
    }

  def payPalIpn =
    Action.async { implicit req =>
      import lila.plan.Patron.PayPal
      lila.plan.PlanForm.ipn
        .bindFromRequest()
        .fold(
          err => {
            if (err.errors("txn_type").nonEmpty) {
              logger.debug(s"Plan.payPalIpn ignore txn_type = ${err.data get "txn_type"}")
              fuccess(Ok)
            } else {
              logger.error(s"Plan.payPalIpn invalid data ${err.toString}")
              fuccess(BadRequest)
            }
          },
          ipn =>
            if (ipn.isCancel)
              env.plan.api.onPaypalSubscriptionCancel(
                userId = ipn.userId,
                subId = ipn.subId map PayPal.SubId.apply,
                ip = lila.common.HTTPRequest.lastRemoteAddress(req).value,
                key = get("key", req) | "N/A",
              ) inject Ok
            else
              env.plan.api.onPaypalCharge(
                userId = ipn.userId,
                email = ipn.email map PayPal.Email.apply,
                subId = ipn.subId map PayPal.SubId.apply,
                cents = lila.plan.Cents(ipn.grossCents),
                currency = ipn.currency,
                paymentStatus = ipn.paymentStatus,
                name = ipn.name,
                txnId = ipn.txnId,
                ip = lila.common.HTTPRequest.lastRemoteAddress(req).value,
                key = get("key", req) | "N/A",
              ) inject Ok,
        )
    }
}
