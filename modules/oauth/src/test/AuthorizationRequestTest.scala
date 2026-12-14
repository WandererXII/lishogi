package lila.oauth

import cats.data.Validated
import org.specs2.mutable.Specification

class AuthorizationRequestTest extends Specification {

  import Protocol._

  private def prompt(scope: Option[String]) =
    AuthorizationRequest
      .Raw(
        clientId = Some("example-app"),
        state = Some("state"),
        redirectUri = Some("https://example.com/callback"),
        responseType = Some("code"),
        codeChallenge = Some("challenge"),
        codeChallengeMethod = Some("S256"),
        scope = scope,
      )
      .prompt
      .toOption
      .get

  "third party authorization request" should {
    "accept grantable scopes" in {
      prompt(Some("challenge:read board:play")).validScopes must_== Validated.valid(
        List(OAuthScope.Challenge.Read, OAuthScope.Board.Play),
      )
    }
    "keep the requested order and drop duplicates" in {
      prompt(Some("board:play  challenge:read board:play")).validScopes must_== Validated.valid(
        List(OAuthScope.Board.Play, OAuthScope.Challenge.Read),
      )
    }
    "accept no scope" in {
      prompt(None).validScopes must_== Validated.valid(Nil)
    }
    "reject web:login, also among valid scopes" in {
      val invalid = Validated.invalid(Error.InvalidScope("web:login"))
      prompt(Some("web:login")).validScopes must_== invalid
      prompt(Some("challenge:read web:login board:play")).validScopes must_== invalid
    }
    "reject unknown scopes" in {
      prompt(Some("challenge:read nope:nope")).validScopes must_== Validated.invalid(
        Error.InvalidScope("nope:nope"),
      )
    }
  }
}
