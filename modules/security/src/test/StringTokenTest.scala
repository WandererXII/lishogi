package lila.security

import scala.concurrent.Await
import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.duration._

import org.joda.time.DateTime
import org.specs2.mutable.Specification

import lila.common.String.base64
import lila.common.config.Secret

class StringTokenTest extends Specification {

  def await[A](f: Fu[A]): A = Await.result(f, 5 seconds)

  private val secret = Secret("shared-secret")
  private val user   = "some-user_1"

  private def tokener(
      currentValue: String = "v1",
      lifetime: Option[FiniteDuration] = 1.hour.some,
      secret: Secret = secret,
  ) = new StringToken(secret, _ => fuccess(currentValue), lifetime)

  private def minutesAgo(m: Int) = await(tokener().makeAt(user, DateTime.now minusMinutes m))

  "string token" should {
    "keep the payload" in {
      await(tokener() read await(tokener() make user)) must beSome(user)
      val forever = tokener(lifetime = None)
      await(forever read await(forever make user)) must beSome(user)
    }
    "support the separator in the payload" in {
      forall(List("a|b", "|a||b|", "|")) { payload =>
        await(tokener() read await(tokener() make payload)) must beSome(payload)
      }
    }
    "be usable as a path segment" in {
      // standard base64 has a slash here
      val payload = "abc a?b@example.com"
      base64.encode(payload) must contain("/")
      val token = await(tokener() make payload)
      token must beMatching("[A-Za-z0-9_=-]+")
      await(tokener() read token) must beSome(payload)
    }
    "read tokens in standard base64" in {
      val payload = "abc a?b@example.com"
      val token   = await(tokener() make payload)
      val old     = base64.encode(base64.decode(token).get)
      old must_!= token
      await(tokener() read old) must beSome(payload)
    }
    "be rejected if malformed" in {
      forall(List("", "|", "||", "|||", "no separator", "one|separator", "two|sepa|rators")) {
        str =>
          await(tokener() read base64.encode(str)) must beNone
      }
    }
    "not contain the current value" in {
      val value   = "0123456789abcdef" * 8
      val decoded = base64.decode(await(tokener(value) make user)).get
      decoded must beMatching("""some-user_1\|\d{13}:[0-9a-f]{6}\|[0-9a-f]{14}""")
      // a plain hash would let anyone check guesses, the hmac needs the secret
      val other = base64.decode(await(tokener(value, secret = Secret("other")) make user)).get
      decoded.split(':')(1).take(6) must_!= other.split(':')(1).take(6)
    }
    "be rejected once the current value changes" in {
      await(tokener("v2") read await(tokener("v1") make user)) must beNone
    }
    "be rejected with another secret" in {
      await(tokener(secret = Secret("other")) read await(tokener() make user)) must beNone
    }
    "expire" in {
      await(tokener() read minutesAgo(59)) must beSome(user)
      await(tokener() read minutesAgo(61)) must beNone
    }
    "be rejected if the date is tampered with" in {
      val decoded = base64.decode(minutesAgo(61)).get
      val later   = decoded.replaceFirst("""\d{13}""", DateTime.now.getMillis.toString)
      later must_!= decoded
      await(tokener() read base64.encode(later)) must beNone
    }
    "be rejected without a date if it should expire" in {
      await(tokener() read await(tokener(lifetime = None) make user)) must beNone
    }
    "not be interchangeable with login tokens" in {
      val login = LoginToken.makeTokener(secret, 20 minutes)
      await(tokener() read await(login make user)) must beNone
      await(login read await(tokener() make user)) must beNone
    }
  }
}
