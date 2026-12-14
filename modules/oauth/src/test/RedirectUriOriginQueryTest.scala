package lila.oauth

import org.specs2.mutable.Specification

class RedirectUriOriginQueryTest extends Specification {

  import Protocol._

  private def uri(raw: String)    = RedirectUri.from(raw).toOption.get
  private def origin(raw: String) = uri(raw).clientOrigin
  private val code                = AuthorizationCode("liu_abc")
  private val state               = Some(State("st"))

  "clientOrigin" should {
    "keep non default ports" in {
      origin("http://localhost:8080/cb") === "http://localhost:8080"
      origin("http://localhost:3000/cb") === "http://localhost:3000"
      origin("https://example.com:8443/x") === "https://example.com:8443"
    }
    "drop default ports and userinfo" in {
      origin("https://example.com/x") === "https://example.com"
      origin("https://example.com:443/x") === "https://example.com"
      origin("HTTP://LocalHost:80/cb") === "http://localhost"
      origin("https://u:p@example.com/x") === "https://example.com"
    }
    "keep host and port of custom schemes" in {
      origin("capacitor://localhost") === "capacitor://localhost"
      origin("capacitor://localhost/x?a=b#f") === "capacitor://localhost"
      origin("capacitor://my.app/x") === "capacitor://my.app"
      origin("ionic://u@My.App:99/x") === "ionic://my.app:99"
      origin("ionic:/cb") === "ionic:/cb"
    }
  }

  "code and error redirects" should {
    "keep the client's query" in {
      uri("https://app.example/cb?provider=lishogi").code(code, state) ===
        "https://app.example/cb?provider=lishogi&code=liu_abc&state=st"
      uri("https://app.example/cb?provider=lishogi").error(Error.AccessDenied, state) ===
        "https://app.example/cb?provider=lishogi&error=access_denied&error_description=user+cancelled+authorization&state=st"
      uri("capacitor://localhost/cb?a=1").code(code, None) ===
        "capacitor://localhost/cb?a=1&code=liu_abc&state="
    }
    "work without a query" in {
      uri("https://app.example/cb").code(
        code,
        state,
      ) === "https://app.example/cb?code=liu_abc&state=st"
      uri("https://app.example/cb?").code(
        code,
        state,
      ) === "https://app.example/cb?code=liu_abc&state=st"
    }
    "replace params we set" in {
      uri("https://app.example/cb?code=old&x=1&state=s&error").code(code, state) ===
        "https://app.example/cb?x=1&code=liu_abc&state=st"
    }
  }

  "invalid scope description" should {
    "not be url encoded" in {
      Error.InvalidScope("challenge:reed").description === "invalid scope: challenge:reed"
      uri("https://app.example/cb").error(Error.InvalidScope("challenge:reed"), None) ===
        "https://app.example/cb?error=invalid_scope&error_description=invalid+scope%3A+challenge%3Areed&state="
    }
  }
}
