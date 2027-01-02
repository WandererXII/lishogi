package views.html
package user

import controllers.routes
import play.api.i18n.Lang

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.rating.PerfType
import lila.user.User

object list {

  def apply(
      tourneyWinners: List[lila.tournament.Winner],
      online: List[User],
      leaderboards: lila.user.Perfs.Leaderboards,
      nbAllTime: List[User.LightCount],
  )(implicit ctx: Context) =
    views.html.base.layout(
      title = trans.players.txt(),
      moreCss = cssTag("user.list"),
      openGraph = lila.app.ui
        .OpenGraph(
          title = s"${trans.players.txt()} - ${trans.leaderboards.txt()}",
          url = s"$netBaseUrl${routes.User.list.url}",
          description = trans.bestPlayersInVariousCategories.txt(),
        )
        .some,
      // todo later - withHrefLangs = lila.i18n.LangList.All.some
    ) {
      main(cls := "page-menu")(
        bits.communityMenu("leaderboard"),
        div(cls := "page-menu__content box box-pad")(
          h1(trans.leaderboard()),
          div(cls := "community")(
            bits.leaderboard(h2(trans.onlinePlayers()))(
              online map { u =>
                a(cls := "slist-light__row", href := userUrl(u.username, mod = false))(
                  showUsername(u, withLink = false),
                  span(showBestPerf(u)),
                )
              },
            ),
            div(cls := "leaderboards")(
              userTopPerf(leaderboards.realTime, PerfType.RealTime),
              userTopPerf(leaderboards.correspondence, PerfType.Correspondence),
              userTopActive(nbAllTime),
              tournamentWinners(tourneyWinners),
              userTopPerf(leaderboards.minishogi, PerfType.Minishogi),
              userTopPerf(leaderboards.chushogi, PerfType.Chushogi),
              userTopPerf(leaderboards.annanshogi, PerfType.Annanshogi),
              userTopPerf(leaderboards.kyotoshogi, PerfType.Kyotoshogi),
              userTopPerf(leaderboards.checkshogi, PerfType.Checkshogi),
              userTopPerf(leaderboards.dobutsu, PerfType.Dobutsu),
            ),
          ),
        ),
      )
    }

  private def tournamentWinners(winners: List[lila.tournament.Winner])(implicit ctx: Context) =
    bits.leaderboard(
      h2(cls := "text", dataIcon := Icons.trophy)(trans.tournamentWinners()),
      routes.Tournament.leaderboard.some,
      modifier = "slist-light--winners",
    )(
      winners take 10 map views.html.tournament.leaderboard.winnerRow,
    )

  private def userTopPerf(users: List[User.LightPerf], perfType: PerfType)(implicit lang: Lang) =
    bits.leaderboard(
      h2(cls := "text", dataIcon := perfType.icon)(perfType.trans),
      routes.User.topNb(200, perfType.key).some,
    )(
      users map { l =>
        a(cls := "slist-light__row", href := userUrl(l.user.name, mod = false))(
          showUsernameLight(l.user, rating = l.rating.some, withLink = false),
          span(l.rating),
        )
      },
    )

  private def userTopActive(users: List[User.LightCount])(implicit ctx: Context) =
    bits.leaderboard(
      h2(cls := "text", dataIcon := Icons.challenge)(trans.activePlayers()),
    )(
      users map { u =>
        a(cls := "slist-light__row", href := userUrl(u.user.name, mod = false))(
          showUsernameLight(u.user, withLink = false),
          span(title := trans.gamesPlayed.txt())(s"#${u.count.localize}"),
        )
      },
    )
}
