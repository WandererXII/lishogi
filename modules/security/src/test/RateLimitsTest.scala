package lila.security

import scala.concurrent.Await
import scala.concurrent.duration._

import play.api.test.FakeRequest

import org.specs2.mutable.Specification

import lila.common.EmailAddress
import lila.common.IpAddress
import lila.common.config._

class RateLimitsTest extends Specification {

  private def make(enforce: Boolean = true) =
    new RateLimits(
      NetConfig(
        domain = NetDomain("localhost"),
        prodDomain = NetDomain("lishogi.org"),
        baseUrl = BaseUrl("http://localhost"),
        assetDomain = AssetDomain("localhost"),
        assetBaseUrl = "http://localhost",
        socketDomains = Nil,
        crawlable = false,
        rateLimit = RateLimit(enforce),
        email = EmailAddress("contact@example.com"),
        ip = IpAddress("127.0.0.1"),
      ),
    )

  private def req(ip: String) = FakeRequest().withConnection(
    play.api.mvc.request.RemoteConnection(ip, secure = false, clientCertificateChain = None),
  )

  private def passes(res: Fu[Boolean]) = Await.result(res, 1.second)

  private def recover(limits: RateLimits, email: String, ip: String) =
    passes {
      limits.accountRecovery(EmailAddress(email), req(ip))(fuTrue)(fuFalse)
    }

  "account recovery" should {
    "limit an email across IPs" in {
      val limits = make()
      (1 to 6).forall(i => recover(limits, "a@example.com", s"1.1.1.$i")) must beTrue
      recover(limits, "a@example.com", "1.1.1.7") must beFalse
      recover(limits, "A@example.com", "1.1.1.8") must beFalse
      recover(limits, "b@example.com", "1.1.1.9") must beTrue
    }
    "not let one IP lock the owner out" in {
      val limits = make()
      (1 to 3).forall(_ => recover(limits, "owner@example.com", "1.1.1.1")) must beTrue
      (1 to 5).exists(_ => recover(limits, "Owner@example.com", "1.1.1.1")) must beFalse
      recover(limits, "owner@example.com", "2.2.2.2") must beTrue
    }
    "limit an IP across emails" in {
      val limits = make()
      (1 to 10).forall(i => recover(limits, s"a$i@example.com", "1.1.1.1")) must beTrue
      recover(limits, "b@example.com", "1.1.1.1") must beFalse
    }
    "not use up the credits of an email when blocked by IP" in {
      val limits = make()
      (1 to 10) foreach { i => recover(limits, s"a$i@example.com", "1.1.1.1") }
      (1 to 5).exists(_ => recover(limits, "owner@example.com", "1.1.1.1")) must beFalse
      recover(limits, "owner@example.com", "2.2.2.2") must beTrue
    }
  }

  "password hash" should {
    def hash(limits: RateLimits, usernameOrEmail: String = "someuser", ip: String = "1.1.1.1") =
      passes {
        limits.passwordHash(usernameOrEmail, req(ip))(_ => fuTrue)(fuFalse)
      }
    // a different IP for each attempt, at most 5 attempts per IP
    def ip(i: Int) = s"3.3.${i / 5}.${i % 5}"
    "limit a user per IP" in {
      val limits = make()
      (1 to 5).forall(_ => hash(limits)) must beTrue
      hash(limits) must beFalse
      hash(limits, "otheruser") must beTrue
    }
    "not let one IP lock the owner out" in {
      val limits = make()
      (1 to 50).foreach(_ => hash(limits))
      hash(limits, ip = "2.2.2.2") must beTrue
    }
    "limit a user across IPs" in {
      val limits = make()
      (1 to 20).forall(i => hash(limits, ip = ip(i))) must beTrue
      hash(limits, ip = "2.2.2.2") must beFalse
    }
    "not use up the credits of a user when blocked by IP" in {
      val limits = make()
      (1 to 60).foreach(i => hash(limits, s"user$i"))
      (1 to 5).exists(_ => hash(limits)) must beFalse
      (1 to 20).forall(i => hash(limits, ip = ip(i))) must beTrue
    }
    "not let visitors use up the credits of an identified user" in {
      val limits = make()
      def own    = passes(limits.ownPasswordHash("someuser", req("2.2.2.2"))(_ => fuTrue)(fuFalse))
      (1 to 21).foreach(i => hash(limits, ip = ip(i)))
      hash(limits, ip = "4.4.4.4") must beFalse
      (1 to 10).forall(_ => own) must beTrue
      own must beFalse
    }
    "limit a user regardless of case" in {
      val limits = make()
      (1 to 5).forall(_ => hash(limits, "someuser")) must beTrue
      hash(limits, "SomeUser") must beFalse
    }
    "limit an email across its aliases" in {
      val limits = make()
      (1 to 5).forall(i => hash(limits, s"someuser+$i@gmail.com")) must beTrue
      hash(limits, "Some.User@gmail.com") must beFalse
      hash(limits, "someuser@gmail.com@") must beFalse
      hash(limits, "other@gmail.com") must beTrue
    }
    "not limit when not enforced" in {
      val limits = make(enforce = false)
      (1 to 60).forall(_ => hash(limits)) must beTrue
    }
  }

  "email forms" should {
    "be limited per IP" in {
      val limits          = make()
      def err(ip: String) = passes(limits.emailForm(req(ip))(fuTrue)(fuFalse))
      (1 to 30).forall(_ => err("1.1.1.1")) must beTrue
      err("1.1.1.1") must beFalse
      err("2.2.2.2") must beTrue
    }
  }

  "email confirm" should {
    def confirm(limits: RateLimits, username: String, email: String) =
      passes {
        limits.emailConfirm(
          EmailConfirm.UserEmail(username, EmailAddress(email)),
          req("1.1.1.1"),
        )(fuTrue)(fuFalse)
      }
    "limit an email across users and aliases" in {
      val limits = make()
      (1 to 3).forall(i => confirm(limits, s"user$i", s"someuser+$i@gmail.com")) must beTrue
      confirm(limits, "user4", "Some.User@gmail.com") must beFalse
      confirm(limits, "user5", "other@gmail.com") must beTrue
    }
  }
}
