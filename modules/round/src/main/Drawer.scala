package lila.round

import lila.common.Bus
import lila.game.Event
import lila.game.Game
import lila.game.Pov
import lila.game.Progress
import lila.i18n.{ I18nKeys => trans }

final private[round] class Drawer(
    messenger: Messenger,
    finisher: Finisher,
)(implicit ec: scala.concurrent.ExecutionContext) {

  def yes(pov: Pov)(implicit proxy: GameProxy): Fu[Events] = pov.game.drawable ?? {
    pov match {
      case pov if pov.opponent.isOfferingDraw =>
        finisher.other(
          pov.game,
          _.Draw,
          winner = none,
        ) >>- messenger.systemTrans(pov.game, trans.drawOfferAccepted)

      case Pov(g, color) if g playerCanOfferDraw color =>
        val progress = Progress(g) map { g =>
          g.updatePlayer(color, _ offerDraw g.plies)
        }
        messenger.systemTrans(g, trans.xOffersDraw, (color, g.isHandicap).some)
        proxy.save(progress) >>-
          publishDrawOffer(progress.game) inject
          List(Event.DrawOffer(by = color.some))
      case _ => fuccess(List(Event.ReloadOwner))
    }
  }

  // also on paused games: sealing a move declines the opponent's offer, like a normal move
  def no(pov: Pov)(implicit proxy: GameProxy): Fu[Events] =
    (pov.game.drawable || pov.game.paused) ?? {
      pov match {
        case Pov(g, color) if pov.player.isOfferingDraw =>
          messenger.systemTrans(g, trans.drawOfferCanceled)
          val progress = Progress(g) map { g =>
            g.updatePlayer(color, _.removeDrawOffer)
          }
          proxy.save(progress) >>-
            publishBoardDrawState(progress.game) inject
            List(Event.DrawOffer(by = none))
        case Pov(g, color) if pov.opponent.isOfferingDraw =>
          messenger.systemTrans(g, trans.xDeclinesDraw, (color, g.isHandicap).some)
          val progress = Progress(g) map { g =>
            g.updatePlayer(!color, _.removeDrawOffer)
          }
          proxy.save(progress) >>-
            publishBoardDrawState(progress.game) inject
            List(Event.DrawOffer(by = none))
        case _ => fuccess(List(Event.ReloadOwner))
      }
    }

  def claim(pov: Pov)(implicit proxy: GameProxy): Fu[Events] =
    (pov.game.playable && pov.game.history.fourfoldRepetition) ?? finisher.other(
      pov.game,
      _.Draw,
      winner = none,
    )

  def force(game: Game)(implicit proxy: GameProxy): Fu[Events] =
    game.playable ?? finisher.other(game, _.Draw, winner = none)

  private def publishDrawOffer(game: Game): Unit = if (game.nonAi) {
    if (game.isCorrespondence)
      Bus.publish(
        lila.hub.actorApi.round.CorresDrawOfferEvent(game.id),
        "offerEventCorres",
      )
    publishBoardDrawState(game)
  }

  // Bot/Board game streams push a gameState on it, also when an offer is withdrawn or declined
  private def publishBoardDrawState(game: Game): Unit =
    if (game.nonAi && lila.game.Game.isBoardOrBotCompatible(game))
      Bus.publish(
        lila.game.actorApi.BoardDrawOffer(game),
        lila.game.actorApi.BoardDrawOffer makeChan game.id,
      )
}
