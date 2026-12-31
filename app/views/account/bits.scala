package views.html
package account

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.pref.PrefCateg

object bits {

  def categName(categ: lila.pref.PrefCateg)(implicit ctx: Context): String =
    categ match {
      case PrefCateg.Board   => trans.board.txt()
      case PrefCateg.Players => trans.players.txt()
      case PrefCateg.Game    => trans.games.txt()
      case PrefCateg.Privacy => trans.privacy.txt()
    }
}
