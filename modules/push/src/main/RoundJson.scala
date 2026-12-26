package lila.push

import play.api.libs.json.JsObject

import lila.game.Pov

// what the app needs to update its copy of a game, for the player of the pov only
final class RoundJson(f: Pov => Fu[JsObject]) extends (Pov => Fu[JsObject]) {
  def apply(pov: Pov) = f(pov)
}
