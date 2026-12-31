package lila.plan

import org.joda.time.DateTime

case class Patron(
    _id: Patron.UserId,
    payPal: Option[Patron.PayPal] = none,
    free: Option[Patron.Free] = none,
    expiresAt: Option[DateTime] = none,
    lifetime: Option[Boolean] = None,
    patreon: Option[Boolean] = None,
) {

  def id = _id

  def userId = _id.value

  def expireInOneMonth: Patron =
    copy(
      expiresAt = DateTime.now.plusMonths(1).plusDays(7).some,
    )

  def removePayPal =
    copy(
      payPal = none,
      expiresAt = none,
    )

  def isDefined = payPal.isDefined

  def isLifetime = ~lifetime

  def isPatreon = ~patreon

  // What is in effect, first match wins: lifetime and Patreon ignore expiresAt (see Expiration)
  def describe: String =
    if (isLifetime) "lifetime, never expires"
    else if (isPatreon) "Patreon, until cancelled"
    else
      expiresAt.fold("no current plan") { date =>
        val until = s"until ${date.toString("yyyy-MM-dd")}"
        if (payPal.exists(_.renew)) s"PayPal subscription, $until unless renewed"
        else if (free.isDefined) s"free month, $until"
        else if (payPal.isDefined) s"PayPal donation, $until"
        else s"cancelled Patreon, $until"
      }
}

object Patron {

  case class UserId(value: String) extends AnyVal

  case class PayPal(
      email: Option[PayPal.Email],
      subId: Option[PayPal.SubId],
      lastCharge: DateTime,
  ) {

    def renew = subId.isDefined
  }
  object PayPal {
    case class Email(value: String) extends AnyVal
    case class SubId(value: String) extends AnyVal
  }

  case class Free(at: DateTime)
}
