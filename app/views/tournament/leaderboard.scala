package views.html.tournament

import controllers.routes
import play.api.i18n.Lang

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.rating.PerfType

object leaderboard {

  private def freqWinner(w: lila.tournament.Winner)(implicit lang: Lang) =
    tr(
      td(showUsernameById(w.userId.some)),
      td(cls := "name")(
        a(
          title := s"${w.trans} - ${showDate(w.date)}",
          href  := routes.Tournament.show(w.tourId),
        )(w.trans),
      ),
    )

  private def freqWinners(fws: lila.tournament.FreqWinners, perfType: PerfType)(implicit
      lang: Lang,
  ) =
    views.html.user.bits.leaderboard(
      h2(cls := "text", dataIcon := perfType.icon)(perfType.trans),
    )(
      List(fws.yearly, fws.monthly, fws.custom).flatten.map(freqWinner),
    )

  def apply(winners: lila.tournament.AllWinners)(implicit ctx: Context) =
    views.html.base.layout(
      title = trans.tournamentLeaderboard.txt(),
      moreCss = cssTag("tournament.leaderboard"),
    ) {

      main(cls := "page-menu")(
        views.html.user.bits.communityMenu("tournament"),
        div(cls := "page-menu__content box box-pad")(
          h1(trans.tournamentWinners()),
          div(cls := "leaderboards")(
            freqWinners(winners.realTime, PerfType.RealTime),
            freqWinners(winners.correspondence, PerfType.Correspondence),
            lila.tournament.WinnersApi.variants.map { v =>
              PerfType.byVariant(v).map { pt =>
                winners.variants.get(pt.key).map { w =>
                  freqWinners(w, pt)
                }
              }
            },
          ),
        ),
      )
    }
}
