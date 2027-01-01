package lila.plan

import java.time.Instant

case class Charge(
    _id: String, // random
    userId: Option[String],
    payPal: Option[Charge.PayPal] = none,
    cents: Cents,
    date: Instant,
) {

  def id = _id

  def isPayPal = payPal.nonEmpty

  def serviceName =
    if (isPayPal) "paypal"
    else "patreon" // only setPatreon records charges without payPal

  def lifetimeWorthy = cents >= Cents.lifetime
}

object Charge {

  def make(
      userId: Option[String],
      payPal: Option[Charge.PayPal] = none,
      cents: Cents,
  ) =
    Charge(
      _id = lila.common.ThreadLocalRandom nextString 8,
      userId = userId,
      payPal = payPal,
      cents = cents,
      date = nowInstant,
    )

  case class PayPal(
      ip: Option[String],
      name: Option[String],
      email: Option[String],
      txnId: Option[String],
      subId: Option[String],
  )
}
