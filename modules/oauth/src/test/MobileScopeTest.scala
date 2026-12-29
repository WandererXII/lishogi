package lila.oauth

import cats.data.Validated
import org.joda.time.DateTime
import org.specs2.mutable.Specification

class MobileScopeTest extends Specification {

  import OAuthScope._
  import Protocol._

  private val appId  = "lishogi_mobile"
  private val appUri = "org.lishogi.mobile://login-callback"

  private def prompt(
      clientId: Option[String] = Some(appId),
      redirectUri: String = appUri,
      scope: String = "web:mobile",
  ) =
    AuthorizationRequest
      .Raw(
        clientId = clientId,
        state = Some("state"),
        redirectUri = Some(redirectUri),
        responseType = Some("code"),
        codeChallenge = Some("challenge"),
        codeChallengeMethod = Some("S256"),
        scope = Some(scope),
      )
      .prompt

  private def scopesOf(p: Validated[Error, AuthorizationRequest.Prompt]) = p.andThen(_.validScopes)

  private val user = lila.user.User(
    id = "user",
    username = "User",
    perfs = lila.user.Perfs.default,
    count = lila.user.Count.default,
    enabled = true,
    roles = Nil,
    playTime = None,
    createdAt = DateTime.now,
    seenAt = None,
    kid = false,
    lang = None,
    plan = lila.user.Plan.empty,
    marks = lila.user.UserMarks.empty,
  )

  private def authorized(p: Validated[Error, AuthorizationRequest.Prompt]) =
    p.andThen(_.authorize(user)).map(_.scopes)

  private val refused = Validated.invalid(Error.InvalidScope("web:mobile"))

  "web:mobile" should {
    "be granted to the app" in {
      scopesOf(prompt()) must_== Validated.valid(List(Web.Mobile))
      authorized(prompt()) must_== Validated.valid(List(Web.Mobile))
    }
    "be refused to other clients" in {
      List(
        None,
        Some(""),
        Some("example-app"),
        Some("Lishogi_Mobile"),
        Some("lishogi_mobile "),
      ) must
        contain { (id: Option[String]) =>
          scopesOf(prompt(clientId = id)) must_== refused
          authorized(prompt(clientId = id)).isInvalid must beTrue
        }.forall
    }
    "be refused with another redirect_uri" in {
      List(
        "https://example.com/callback",
        "http://localhost:8080",
        "capacitor://login-callback",
        "capacitor://org.lishogi.mobile/login-callback",
      ) must contain { (uri: String) =>
        scopesOf(prompt(redirectUri = uri)) must_== refused
        authorized(prompt(redirectUri = uri)) must_== refused
      }.forall
    }
    "not bring web:login along" in {
      scopesOf(prompt(scope = "web:mobile web:login")) must_== Validated.invalid(
        Error.InvalidScope("web:login"),
      )
    }
  }

  "isMobileApp" should {
    def isMobileApp(p: Validated[Error, AuthorizationRequest.Prompt]) =
      p.toOption.map(_.isMobileApp)
    "need both the client id and the redirect_uri of the app" in {
      isMobileApp(prompt()) must beSome(true)
      isMobileApp(prompt(clientId = Some("example-app"))) must beSome(false)
      isMobileApp(prompt(redirectUri = "https://example.com/callback")) must beSome(false)
    }
  }

  "redirect_uri of the app" should {
    "be the only one allowed on its scheme" in {
      RedirectUri.from(appUri).isValid must beTrue
      List(
        "org.lishogi.mobile://login-callback/",
        "org.lishogi.mobile://login-callback/x",
        "org.lishogi.mobile://login-callback?a=b",
        "org.lishogi.mobile://login-callback#a",
        "org.lishogi.mobile://other",
        "org.lishogi.mobile.evil://login-callback",
        "org.lishogi.mobile:login-callback",
      ) must contain { (uri: String) => RedirectUri.from(uri).isValid must beFalse }.forall
    }
    "receive the code" in {
      val uri = RedirectUri.unchecked(RedirectUri.from(appUri).toOption.get.value.toString)
      uri.isMobileApp must beTrue
      uri.clientOrigin must_== appUri
      uri.matches(UncheckedRedirectUri(appUri)) must beTrue
      uri.code(AuthorizationCode("liu_abc"), Some(State("st"))) must_==
        s"$appUri?code=liu_abc&state=st"
    }
  }

  "scopes stored in the token" should {
    def stored(uri: String, scopes: OAuthScope*) =
      AccessTokenRequest.Granted("user", scopes.toList, RedirectUri.unchecked(uri)).storableScopes
    "keep web:mobile for the app only, and never web:login" in {
      stored(appUri, Web.Mobile, Web.Login) must_== List(Web.Mobile)
      stored("https://example.com/cb", Web.Mobile, Web.Login, Board.Play) must_== List(Board.Play)
    }
  }

  "a web:mobile token" should {
    // Spelled out on purpose: every scope listed here opens routes to the app.
    "satisfy exactly these scopes" in {
      OAuthScope.all.filter(s => satisfies(List(Web.Mobile), List(s))).map(_.key).toSet must_== Set(
        "web:mobile",
        "preference:read",
        "challenge:write",
        "puzzle:read",
      )
    }
    "not be replaceable by all the public scopes" in {
      satisfies(OAuthScope.allButWeb, List(Web.Mobile)) must beFalse
    }
  }

  "other tokens" should {
    "satisfy the scopes they have, and routes without scopes" in {
      satisfies(List(Puzzle.Read), List(Puzzle.Read, Board.Play)) must beTrue
      satisfies(List(Puzzle.Read), List(Board.Play)) must beFalse
      satisfies(Nil, Nil) must beTrue
    }
  }
}
