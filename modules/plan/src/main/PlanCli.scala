package lila.plan

import scala.util.Try

import lila.user.User
import lila.user.UserRepo

final private class PlanCli(
    userRepo: UserRepo,
    api: PlanApi,
)(implicit ec: scala.concurrent.ExecutionContext)
    extends lila.common.Cli {

  def process = {
    case "patron" :: "status" :: username :: Nil =>
      withUser(username)(_ => funit)

    case "patron" :: "charge" :: "paypal" :: username :: usd :: rest if rest.sizeIs <= 1 =>
      withAmount(usd) { cents =>
        withUser(username)(api.addMissedPaypalCharge(_, cents, txnId = rest.headOption))
      }
    case "patron" :: "charge" :: "patreon" :: username :: usd :: Nil =>
      withAmount(usd) { cents =>
        withUser(username)(api.setPatreon(_, cents))
      }
    case "patron" :: "cancel" :: "patreon" :: username :: Nil =>
      withUser(username) { user =>
        api.isPatreon(user) flatMap {
          case true  => api.unsetPatreon(user)
          case false => fufail(s"${user.username} is not a Patreon patron")
        }
      }

    case "patron" :: "give" :: "month" :: username :: Nil =>
      withUser(username)(api.giveMonth)
    case "patron" :: "give" :: "lifetime" :: username :: Nil =>
      withUser(username)(api.setLifetime)

    case "patron" :: _ => fuccess(s"Usage:\n${PlanCli.usage}")
  }

  // every command answers with the resulting status, to show what is in effect
  private def withUser(username: String)(f: User => Funit): Fu[String] =
    userRepo named username flatMap {
      case None       => fuccess(s"User not found: $username")
      case Some(user) => f(user) >> status(user.id)
    }

  private def withAmount(usd: String)(f: Cents => Fu[String]): Fu[String] =
    PlanCli.parseUsd(usd).fold(fuccess(s"Invalid amount: $usd (USD, at least 1)"))(f)

  private def status(userId: User.ID): Fu[String] =
    userRepo byId userId flatMap {
      _.fold(fuccess(s"User not found: $userId")) { user =>
        api.userPatron(user) map { patron =>
          val wings = if (user.plan.active) "active" else "inactive"
          s"${user.username}: $wings, ${patron.fold("never a patron")(_.describe)}"
        }
      }
    }
}

object PlanCli {

  val usage = """patron status {username}
patron charge paypal {username} {usd} [transaction id]
patron charge patreon {username} {usd}
patron cancel patreon {username}
patron give month {username}
patron give lifetime {username}"""

  private[plan] def parseUsd(str: String): Option[Cents] =
    Try(BigDecimal(str) * 100).toOption
      .filter(c => c.isValidInt && c >= 100)
      .map(c => Cents(c.toInt))
}
