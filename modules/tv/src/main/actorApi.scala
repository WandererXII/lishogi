package lila.tv
package actorApi

import lila.game.Game

case class RenderFeaturedTv(game: Game) extends AnyVal

case class FeaturedTvHtml(embed: String, lobby: String)
