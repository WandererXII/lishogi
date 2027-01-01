package views.html.team

import controllers.routes
import play.api.i18n.Lang

import lila.api.Context
import lila.app.mashup.TeamInfo
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._

object tournaments {

  def page(t: lila.team.Team, tours: TeamInfo.PastAndNext)(implicit ctx: Context) = {
    views.html.base.layout(
      title = s"${t.name} - ${trans.tournaments.txt()}",
      moreCss = cssTag("team"),
    ) {
      main(
        div(cls := "box")(
          div(cls := "box__top")(
            h1(
              views.html.team.bits.link(t),
              " - ",
              trans.tournaments(),
            ),
          ),
          div(cls := "team-tournaments team-tournaments--both")(
            div(cls := "team-tournaments__next")(
              h2(cls := "team-tournaments__title")(trans.team.upcomingTourns()),
              table(cls := "slist slist-pad")(
                renderList(tours.next),
              ),
            ),
            div(cls := "team-tournaments__past")(
              h2(cls := "team-tournaments__title")(trans.team.completedTourns()),
              table(cls := "slist slist-pad")(
                renderList(tours.past),
              ),
            ),
          ),
        ),
      )
    }
  }

  def renderList(tours: List[lila.tournament.Tournament])(implicit ctx: Context) =
    tbody(
      tours map { tour =>
        tr(
          cls := List(
            "enterable" -> tour.isEnterable,
            "soon"      -> tour.isNowOrSoon,
          ),
        )(
          td(cls := "icon")(tournamentIconTag(tour)),
          td(cls := "header")(
            a(href := routes.Tournament.show(tour.id))(
              span(cls := "name")(tour.trans),
              span(cls := "setup")(
                tour.timeControl.show,
                " - ",
                tour.perfType.trans,
                tour.position.isDefined option frag(" - ", trans.thematic()),
                " - ",
                tour.mode.fold(trans.casualTournament, trans.ratedTournament)(),
              ),
            ),
          ),
          td(cls := "infos")(
            frag(
              tour.teamBattle.fold(trans.team.teamTournament()) { battle =>
                trans.team.xTeamsBattle.pluralSame(battle.teams.size)
              },
              br,
              renderStartsAt(tour),
            ),
          ),
          td(cls := "text", dataIcon := Icons.person)(tour.nbPlayers.localize),
        )
      },
    )

  private def renderStartsAt(tour: lila.tournament.Tournament)(implicit lang: Lang): Frag =
    if (tour.isEnterable && tour.startsAt.isBeforeNow) trans.playingRightNow()
    else momentFromNowOnce(tour.startsAt)
}
