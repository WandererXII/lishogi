package lila.round

import org.specs2.mutable.Specification

class ResumeOfferExpiryTest extends Specification {

  "resume offers" should {
    "be valid when fresh" in {
      Pauser.ResumeOffers(sente = true, gote = false, at = nowMillis).expired must beFalse
    }
    "expire after the ttl" in {
      val at = nowMillis - Pauser.resumeOfferTtl.toMillis - 1
      Pauser.ResumeOffers(sente = true, gote = false, at = at).expired must beTrue
    }
  }
}
