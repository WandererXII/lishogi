package lila.security

import play.api.data._

import org.specs2.mutable.Specification

import lila.user.TotpSecret

class TwoFactorSecretTest extends Specification {

  private val form = Form(Forms.single("secret" -> SecurityForm.totpSecretMapping))

  private def errors(secret: String) = form.bind(Map("secret" -> secret)).errors.map(_.message)

  "2FA setup secret" should {
    "accept a generated secret" in {
      errors(TotpSecret.random.base32) must beEmpty
    }
    "reject a secret that decodes to nothing" in {
      errors("!!!!") must_== List("invalidTotpSecret")
    }
    "reject a short secret" in {
      errors("AA") must_== List("invalidTotpSecret")
    }
    "reject a full-length secret with invalid characters" in {
      errors("!" + TotpSecret.random.base32.drop(1)) must_== List("invalidTotpSecret")
    }
  }
}
