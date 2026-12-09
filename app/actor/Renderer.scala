package lila.app
package actor

import views.{ html => V }

import akka.actor._

import lila.game.Pov

final private[app] class Renderer extends Actor {

  def receive = {

    case lila.tv.actorApi.RenderFeaturedTv(game) =>
      val pov = Pov first game
      sender() ! lila.tv.actorApi.FeaturedTvHtml(
        embed = V.tv.embed.game(pov).render,
        lobby = V.game.bits.featured(pov).render,
      )

    case lila.puzzle.DailyPuzzle.Render(puzzle, sfen, lastUsi) =>
      sender() ! V.puzzle.bits.daily(puzzle, sfen, lastUsi).render

  }
}
