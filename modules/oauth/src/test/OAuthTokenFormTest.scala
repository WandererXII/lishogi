package lila.oauth

import org.specs2.mutable.Specification

class OAuthTokenFormTest extends Specification {

  private def bind(scopes: String*) =
    OAuthTokenForm.create.bind(
      Map("description" -> "my token") ++ scopes.zipWithIndex.map { case (s, i) =>
        s"scopes[$i]" -> s
      },
    )

  "personal token form" should {
    "accept grantable scopes" in {
      bind("challenge:read", "board:play").value must beSome(
        OAuthTokenForm.Data("my token", List("challenge:read", "board:play")),
      )
    }
    "accept every scope shown in the create form" in {
      bind(OAuthScope.allButWeb.map(_.key): _*).hasErrors must beFalse
    }
    "reject web:login, also among valid scopes" in {
      bind("web:login").hasErrors must beTrue
      bind("challenge:read", "web:login").hasErrors must beTrue
    }
    "reject web:mobile, also among valid scopes" in {
      bind("web:mobile").hasErrors must beTrue
      bind("challenge:read", "web:mobile").hasErrors must beTrue
    }
    "reject unknown scopes" in {
      bind("nope:nope").hasErrors must beTrue
    }
  }

  // Spelled out on purpose: a new scope must be added here deliberately,
  // after deciding whether third parties may be granted it.
  "grantable scopes" should {
    "be exactly the public API scopes" in {
      OAuthScope.grantableByKey.keySet must_== Set(
        "preference:read",
        "preference:write",
        "email:read",
        "challenge:read",
        "challenge:write",
        "study:read",
        "study:write",
        "tournament:write",
        "puzzle:read",
        "team:read",
        "team:write",
        "msg:write",
        "board:play",
        "bot:play",
      )
    }
  }
}
