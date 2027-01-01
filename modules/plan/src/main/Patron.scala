package lila.plan

import java.time.Instant

import lila.common.LilaTime

case class Patron(
    _id: Patron.UserId,
    payPal: Option[Patron.PayPal] = none,
    free: Option[Patron.Free] = none,
    expiresAt: Option[Instant] = none,
    lifetime: Option[Boolean] = None,
    patreon: Option[Boolean] = None,
) {

  def id = _id

  def userId = _id.value

  def expireInOneMonth: Patron =
    copy(
      expiresAt = LilaTime.plusMonths(nowInstant, 1).plusDays(7).some,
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
        val until = s"until ${LilaTime formatDay date}"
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
      lastCharge: Instant,
  ) {

    def renew = subId.isDefined
  }
  object PayPal {
    case class Email(value: String) extends AnyVal
    case class SubId(value: String) extends AnyVal
  }

  case class Free(at: Instant)
}
