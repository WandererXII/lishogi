package lila.security

import scala.concurrent.Await
import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.duration._

import org.specs2.mutable.Specification

import lila.common.EmailAddress
import lila.common.config.Secret

class EmailChangeTest extends Specification {

  import EmailChange._

  def await[A](f: Fu[A]): A = Await.result(f, 5 seconds)

  private val tokener = new StringToken(
    secret = Secret("secret"),
    getCurrentValue = _ => fuccess("old@example.com"),
    lifetime = 1.hour.some,
  )

  private def roundTrip(email: String) =
    await(
      tokener read await(tokener make writePayload("someuser", EmailAddress(email))),
    ) flatMap readPayload

  private def payload(email: String) = "someuser" -> EmailAddress(email)

  "email change token" should {
    "keep user and email" in {
      roundTrip("new@example.com") must beSome(payload("new@example.com"))
    }
    "use a payload separator that can't be in an email" in {
      EmailAddress.from(s"a${payloadSeparator}b@example.com") must beNone
      EmailAddress.from(s"ab@exam${payloadSeparator}ple.com") must beNone
    }
    "support emails with the token separator" in {
      roundTrip("a|b@example.com") must beSome(payload("a|b@example.com"))
      roundTrip("|a||b|@example.com") must beSome(payload("|a||b|@example.com"))
    }
    "be rejected if tampered with" in {
      val token   = await(tokener make writePayload("someuser", EmailAddress("new@example.com")))
      val decoded = lila.common.String.base64.decode(token).get
      await(
        tokener read lila.common.String.base64.encode(decoded.replace("new@", "evil@")),
      ) must beNone
    }
    "not read other payloads" in {
      readPayload("someuser") must beNone
      readPayload(s"someuser${payloadSeparator}notanemail") must beNone
      readPayload(s"someuser${payloadSeparator}new@example.com${payloadSeparator}extra") must beNone
    }
  }
}
