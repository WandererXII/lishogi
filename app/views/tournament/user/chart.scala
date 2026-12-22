package views.html
package tournament.user

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.user.User

object chart {

  def apply(query: String, user: User, data: lila.tournament.LeaderboardApi.ChartData)(implicit
      ctx: Context,
  ) =
    bits.layout(
      query = query,
      userOpt = user.some,
      path = "chart",
    ) {
      div(cls := "tournament-stats")(
        div(cls := "box__pad")(
          h1(trans.xTournamentStats(showUsername(user, withOnline = true))),
          p(
            trans.rankAvgExplanation(),
            br,
            trans.rankAvgExample(),
          ),
          p(
            trans.averagesAreX(
              a(href := "http://dictionary.reference.com/help/faq/language/d72.html")(
                trans.medians(),
              ),
            ),
          ),
        ),
        table(cls := "slist slist-pad perf-results")(
          thead(
            tr(
              th,
              th(trans.tournaments()),
              th(trans.pointsAvg()),
              th(trans.pointsSum()),
              th(trans.rankAvg()),
            ),
          ),
          tbody(
            data.perfResults.map {
              case (pt, res) => {
                tr(
                  th(iconTag(pt.icon, pt.trans)),
                  td(res.nb.localize),
                  td(res.points.median.map(_.localize)),
                  td(res.points.sum.localize),
                  td(res.rankPercentMedian, "%"),
                )
              }
            },
            tr(
              th(trans.totalRow()),
              td(data.allPerfResults.nb.localize),
              td(data.allPerfResults.points.median.map(_.localize)),
              td(data.allPerfResults.points.sum.localize),
              td(data.allPerfResults.rankPercentMedian, "%"),
            ),
          ),
        ),
      )
    }
}
