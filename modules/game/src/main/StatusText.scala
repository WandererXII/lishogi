package lila.game

import shogi.Color
import shogi.Status

object StatusText {

  import Status._

  def apply(status: Status, win: Option[Color]): String =
    status match {
      case Aborted                        => "Game was aborted."
      case Paused                         => "Game was adjourned."
      case Mate                           => s"${winner(win)} wins by checkmate."
      case Resign                         => s"${loser(win)} resigns."
      case UnknownFinish if win.isDefined => s"${winner(win)} wins."
      case UnknownFinish                  => "The game is a draw."
      case Stalemate                      => s"${winner(win)} wins by stalemate."
      case TryRule                        => s"${winner(win)} wins by try rule."
      case Impasse27                      => s"${winner(win)} wins by impasse."
      case PerpetualCheck                 => s"${loser(win)} lost due to perpetual check."
      case Repetition if win.isDefined    => s"${winner(win)} won due to repetition." // minishogi
      case Repetition                     => s"The game is a draw due to repetition."
      case RoyalsLost                     => s"${winner(win)} wins by capturing all royal pieces."
      case BareKing                       => s"${winner(win)} wins due to bare king rule."
      case Check                          => s"${winner(win)} wins by check."
      case IllegalMove                    => s"${loser(win)} made an illegal move."
      case Timeout if win.isDefined       => s"${loser(win)} left the game."
      case Timeout | Draw                 => "The game is a draw."
      case Outoftime                      => s"${winner(win)} wins on time."
      case NoStart                        => s"${loser(win)} wins by forfeit."
      case Cheat                          => "Cheat detected."
      case _                              => ""
    }

  def apply(game: lila.game.Game): String = apply(game.status, game.winnerColor)

  private def winner(win: Option[Color]) = win.??(_.toString)
  private def loser(win: Option[Color])  = winner(win.map(!_))
}
