package lila.security

import scala.concurrent.Await
import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.duration._

import org.joda.time.DateTime
import org.specs2.mutable.Specification

import lila.common.config.Secret

class LoginTokenTest extends Specification {

  def await[A](f: Fu[A]): A = Await.result(f, 5 seconds)

  private val secret  = Secret("shared-secret")
  private val tokener = LoginToken.makeTokener(secret, 10 minutes)

  private def makeAt(date: DateTime) = await(tokener.makeAt("someuser", date))

  "login-type tokens" should {
    "be accepted within their lifetime" in {
      await(tokener read await(tokener make "someuser")) must beSome("someuser")
    }
    "be rejected with another secret" in {
      await(
        LoginToken.makeTokener(Secret("other"), 10 minutes) read await(tokener make "someuser"),
      ) must beNone
    }
    "be rejected once expired" in {
      val old = makeAt(DateTime.now.minusMinutes(11))
      await(tokener read old) must beNone
      // still within a longer lifetime
      await(LoginToken.makeTokener(secret, 20 minutes) read old) must beSome("someuser")
    }
  }
}
