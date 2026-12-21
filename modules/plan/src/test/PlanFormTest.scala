package lila.plan

import org.specs2.mutable.Specification

class PlanFormTest extends Specification {

  "PlanForm.ipn" should {
    val charge = Map(
      "txn_id"   -> "T1",
      "txn_type" -> "web_accept",
      "mc_gross" -> "250",
      "mc_fee"   -> "10",
      "custom"   -> "someone",
    )
    val cancel = Map("txn_type" -> "subscr_cancel", "subscr_id" -> "S1", "custom" -> "u")
    "read mc_currency" in {
      val ipn = PlanForm.ipn.bind(charge + ("mc_currency" -> "JPY")).get
      ipn.currency must beSome("JPY")
      ipn.grossCents must_== 25000
      PlanForm.ipn.bind(charge + ("mc_currency" -> "USD")).get.currency must beSome("USD")
    }
    "bind without mc_currency" in {
      PlanForm.ipn.bind(charge).get.currency must beNone
    }
    "accept subscr_cancel without amounts" in {
      val ipn = PlanForm.ipn.bind(cancel).get
      (ipn.isCancel, ipn.subId, ipn.gross) must_== ((true, Some("S1"), None))
    }
    "still require amounts on charges, with a non-txn_type error" in {
      val f = PlanForm.ipn.bind(cancel + ("txn_type" -> "subscr_payment"))
      (f.hasErrors, f.errors("txn_type").isEmpty) must_== ((true, true))
    }
    "bind subscription charges" in {
      val ipn = PlanForm.ipn
        .bind(
          Map(
            "txn_type" -> "subscr_payment",
            "mc_gross" -> "5.5",
            "mc_fee"   -> "0.3",
            "custom"   -> "u",
          ),
        )
        .get
      (ipn.isCancel, ipn.grossCents) must_== ((false, 550))
    }
    "flag other txn types on txn_type" in {
      PlanForm.ipn.bind(cancel + ("txn_type" -> "subscr_eot")).errors("txn_type") must not(beEmpty)
    }
  }

  "MonthlyGoal.percent" should {
    "not throw on a zero or negative goal" in {
      MonthlyGoal(Cents(500), Cents(0)).percent must_== 0
      MonthlyGoal(Cents(500), Cents(-100)).percent must_== 0
      MonthlyGoal(Cents(500), Cents(1000)).percent must_== 50
    }
  }
}
