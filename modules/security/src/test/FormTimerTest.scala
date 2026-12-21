package lila.security

import org.specs2.mutable.Specification

import lila.common.config.Secret

class FormTimerTest extends Specification {

  import FormTimer._

  private val timer = new FormTimer(Secret("secret"))
  private val now   = 1700000000000L
  private val token = timer.make(now)

  "form timer" should {
    "refuse forms submitted too fast" in {
      timer.check(token, now) must_== TooFast
      timer.check(token, now + 2999) must_== TooFast
      timer.check(timer.make(now + 5000), now) must_== TooFast
    }
    "accept forms submitted after the delay" in {
      timer.check(token, now + 3000) must_== Ok
      timer.check(token, now + maxAge.toMillis) must_== Ok
    }
    "refuse old forms" in {
      timer.check(token, now + maxAge.toMillis + 1) must_== Expired
    }
    "refuse tampered timestamps" in {
      val signature = token.split(':')(1)
      timer.check(s"${now - 60000}:$signature", now) must_== Invalid
      timer.check(s"$now:", now + 5000) must_== Invalid
      timer.check(s"$now", now + 5000) must_== Invalid
      timer.check(s"$token:x", now + 5000) must_== Invalid
      timer.check("", now) must_== Invalid
      timer.check(":", now) must_== Invalid
      new FormTimer(Secret("other")).check(token, now + 5000) must_== Invalid
    }
    "keep genuine timestamps only" in {
      val fresh = timer.make
      timer.renew(fresh.some) must_== fresh
      timer.renew(token.some) must_!= token
      timer.renew("1:forged".some) must_!= "1:forged"
      timer.check(timer.renew(None)) must_== TooFast
    }
  }
}
