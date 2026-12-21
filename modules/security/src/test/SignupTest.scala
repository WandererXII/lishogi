package lila.security

import play.api.data.Form

import org.specs2.mutable.Specification

import lila.common.config.Secret

class SignupTest extends Specification {

  private val timer = new FormTimer(Secret("secret"))

  private val goodTime = timer.make(nowMillis - 10000)

  private def data(
      honeypot: Option[String] = None,
      formTime: Option[String] = goodTime.some,
  ) =
    SecurityForm.SignupData(
      username = "someuser",
      password = "password",
      email = "someuser@example.com",
      agreement =
        SecurityForm.AgreementData(assistance = true, nice = true, account = true, policy = true),
      fp = None,
      honeypot = honeypot,
      formTime = formTime,
    )

  private def trap(data: SecurityForm.SignupData) = Signup.trap(data, timer)

  "signup traps" should {
    "let humans through" in {
      trap(data()) must beNone
      trap(data(honeypot = "".some)) must beNone
    }
    "catch filled honeypots" in {
      trap(data(honeypot = "https://spam.com".some)) must beSome(Signup.Trap.Honeypot: Signup.Trap)
    }
    "catch bad form times" in {
      trap(data(formTime = None)) must beSome(Signup.Trap.Forged: Signup.Trap)
      trap(data(formTime = "1:a".some)) must beSome(Signup.Trap.Forged: Signup.Trap)
      trap(data(formTime = timer.make.some)) must beSome(Signup.Trap.TooFast: Signup.Trap)
      trap(data(formTime = timer.make(nowMillis - 7200000).some)) must beSome(
        Signup.Trap.Expired: Signup.Trap,
      )
    }
  }

  "signup rate limit cost" should {
    val clean = Signup.Signals(
      ipExists = false,
      ipSusp = false,
      printExists = false,
      printMissing = false,
      weirdUA = false,
      langMissing = false,
    )
    "be 1 for clean clients" in {
      clean.cost must_== 1
    }
    "not punish shared IPs" in {
      clean.copy(ipExists = true).cost must_== 1
    }
    "grow with suspicion" in {
      clean.copy(printMissing = true).cost must_== 3
      clean.copy(printMissing = true, weirdUA = true, langMissing = true).cost must_== 7
    }
  }

  "signup agreements" should {
    val fields = List("assistance", "nice", "account", "policy")
    val form   = Form(SecurityForm.agreement)
    val all    = fields.map(_ -> "true").toMap
    "be accepted when all are checked" in {
      form.bind(all).hasErrors must beFalse
    }
    "all be required" in {
      fields must contain { (field: String) =>
        form.bind(all - field).errors.map(_.key) must_== Seq(field)
        form.bind(all + (field -> "false")).errors.map(_.key) must_== Seq(field)
      }.forall
    }
  }
}
