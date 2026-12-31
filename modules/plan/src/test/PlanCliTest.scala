package lila.plan

import org.joda.time.DateTime
import org.specs2.mutable.Specification

class PlanCliTest extends Specification {

  "PlanCli.parseUsd" should {
    "read dollars and cents" in {
      PlanCli.parseUsd("5") must beSome(Cents(500))
      PlanCli.parseUsd("5.5") must beSome(Cents(550))
      PlanCli.parseUsd("250.00") must beSome(Cents.lifetime)
    }
    "reject anything else" in {
      List("", "abc", "0", "0.99", "-5", "5.555", "99999999999") flatMap
        PlanCli.parseUsd must beEmpty
    }
  }

  "Patron.describe" should {
    val now     = DateTime.now
    val expires = new DateTime(2030, 1, 31, 12, 0)
    val paypal  = Patron.PayPal(None, None, now)
    val sub     = paypal.copy(subId = Patron.PayPal.SubId("S1").some)
    val patron  = Patron(Patron.UserId("u"), expiresAt = expires.some)

    "put lifetime over Patreon over the expiry date" in {
      val all = patron.copy(payPal = sub.some, patreon = true.some, lifetime = true.some)
      all.describe must startWith("lifetime")
      all.copy(lifetime = None).describe must startWith("Patreon")
      all.copy(lifetime = None, patreon = false.some).describe must_==
        "PayPal subscription, until 2030-01-31 unless renewed"
    }
    "tell where a dated plan comes from" in {
      patron.copy(payPal = paypal.some).describe must_== "PayPal donation, until 2030-01-31"
      patron.copy(free = Patron.Free(now).some).describe must_== "free month, until 2030-01-31"
      patron.copy(patreon = false.some).describe must_== "cancelled Patreon, until 2030-01-31"
    }
    "handle an expired plan" in {
      patron.removePayPal.describe must_== "no current plan"
    }
  }
}
