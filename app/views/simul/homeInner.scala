package views.html.simul

import controllers.routes
import play.api.i18n.Lang

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.common.paginator.Paginator
import lila.simul.Simul

object homeInner {

  private val dataDedup = attr("data-dedup")

  // also served by /simul/reload, ui/simul/src/build/home.ts merges it into the page
  def apply(
      pendings: List[Simul],
      createds: List[Simul],
      starteds: List[Simul],
      finisheds: Paginator[Simul],
  )(implicit ctx: Context) = {
    val others = createds.filterNot(c => pendings.exists(_.id == c.id))
    frag(
      div(cls := "simul-list__current")(
        pendings.nonEmpty option section(trans.yourPendingSimuls())(pendings.map(createdRow)),
        section(trans.createdSimuls())(
          if (others.isEmpty)
            tr(cls := "empty")(td(colspan := nbColumns)(trans.study.noneYet()))
          else others.map(createdRow),
        ),
        starteds.nonEmpty option section(trans.eventInProgress())(starteds.map(startedRow)),
      ),
      finishedSection(finisheds),
    )
  }

  def finishedSection(finisheds: Paginator[Simul])(implicit ctx: Context) =
    div(cls := "simul-list__finished")(
      finisheds.nbResults > 0 option section(trans.finished(), "infinitescroll".some)(
        pagerNextTable(finisheds, np => routes.Simul.finished(np).url),
        finisheds.currentPageResults.map(finishedRow),
      ),
    )

  private val nbColumns = 5

  private def section(title: Frag, bodyCls: Option[String] = none)(rows: Frag*) =
    table(cls := "slist")(
      colgroup(
        col(cls := "col-icon"),
        col,
        col(cls := "col-host"),
        col(cls := "col-state"),
        col(cls := "col-players"),
      ),
      thead(tr(th(colspan := nbColumns)(title))),
      tbody(cls := bodyCls)(rows),
    )

  private def createdRow(sim: Simul)(implicit lang: Lang) =
    row(sim, sim.applicants.size)(sim.estimatedStartAt.map(momentFromNow(_)))

  private def startedRow(sim: Simul)(implicit lang: Lang) =
    row(sim, sim.pairings.size)(
      score(sim),
      span(cls := "ongoing")(trans.nbOngoingShort(sim.ongoing)),
    )

  private def finishedRow(sim: Simul)(implicit lang: Lang) =
    row(sim, sim.pairings.size, cls := "paginated", dataDedup := sim.id)(
      score(sim),
      sim.finishedAt.map(momentFromNow(_)),
    )

  private def row(sim: Simul, nbPlayers: Int, mods: Modifier*)(
      state: Frag*,
  )(implicit lang: Lang) = {
    val name = trans.xSimul.txt(sim.name)
    tr(mods)(
      td(cls := "icon")(
        div(cls := "simul-icon")(
          sim.variants match {
            case List(variant) => spriteSvg("tour", s"li-${variant.key}")
            case _             => iconTag(Icons.simul)
          },
        ),
      ),
      td(cls := "header")(
        a(href := routes.Simul.show(sim.id))(
          span(cls := "name", title := name)(name),
          bits.setup(sim),
        ),
      ),
      td(cls := "host")(
        showUsernameById(sim.hostId.some, rating = sim.hostStableRating, withOnline = false),
      ),
      td(cls := "state")(state),
      td(cls := "players")(
        span(cls := "text", dataIcon := Icons.person)(trans.nbPlayers.pluralSame(nbPlayers)),
      ),
    )
  }

  private def score(sim: Simul)(implicit lang: Lang) = {
    def part(nb: Int, key: String, text: Frag) = span(cls := (nb > 0) option key)(text)
    div(cls := "score")(
      part(sim.wins, "win", trans.nbWinsShort(sim.wins)),
      " ",
      part(sim.draws, "draw", trans.nbDrawsShort(sim.draws)),
      " ",
      part(sim.losses, "loss", trans.nbLossesShort(sim.losses)),
    )
  }
}
