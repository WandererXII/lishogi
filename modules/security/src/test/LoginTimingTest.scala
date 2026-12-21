package lila.user // to access PasswordHasher

import scala.concurrent.Await
import scala.concurrent.ExecutionContext.Implicits.global
import scala.concurrent.duration._

import org.specs2.mutable.Specification

import lila.common.config.Secret
import lila.security.SecurityApi

class LoginTimingTest extends Specification {

  private var nbHashes = 0

  private val authenticator = new Authenticator(
    passHasher = new PasswordHasher(
      Secret(Array.fill(16)(1.toByte).toBase64),
      logRounds = 4,
      hashTimer = res => {
        nbHashes = nbHashes + 1
        res
      },
    ),
    userRepo = null,
  )

  private val api = new SecurityApi(
    userRepo = null,
    store = null,
    firewall = null,
    geoIP = null,
    authenticator = authenticator,
    oAuthServer = null,
    tor = null,
  )

  "login without a matching account" should {
    "hash the password once, like a wrong password does" in {
      val form  = Await.result(api.loadLoginForm("not a username!"), 5.seconds)
      val bound = form.bind(Map("username" -> "not a username!", "password" -> "hunter2"))
      bound.errors.map(_.message) must_== List("invalidUsernameOrPassword")
      nbHashes must_== 1
    }
  }
}
