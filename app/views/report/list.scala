package views.html.report

import controllers.routes

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.report.Report

object list {

  def apply(
      reports: List[Report.OfSuspect],
      filter: String,
      counts: lila.report.Room.Counts,
      streamers: Int,
      appeals: Int,
      puzzles: Int,
  )(implicit ctx: Context) =
    layout(filter, counts, streamers, appeals, puzzles)(
      table(cls := "slist slist-pad see")(
        thead(
          tr(
            th("Suspect"),
            th("Reports"),
            th,
          ),
        ),
        tbody(
          reports.map { of =>
            tr(cls := List("new" -> of.open))(
              td(
                showUsername(of.suspect.user, withModLink = true),
                p(cls := "perfs")(showBestPerfs(of.suspect.user, 2)),
                views.html.user.mod.userMarks(of.suspect.user),
              ),
              td(of.reports.toList.map(renderReport)),
              td(
                isGranted(_.UserSpy) option a(
                  href := s"${routes.User.show(of.suspect.user.username)}?mod",
                  cls  := List("button" -> true, "button-empty" -> !of.open),
                )("Mod zone"),
              ),
            )
          },
        ),
      ),
    )

  private def renderReport(r: Report)(implicit ctx: Context) =
    div(cls := "report")(
      div(cls := "report__head")(
        reportScore(r.score),
        strong(r.reason.name),
        r.processedBy.ifTrue(r.closed) map { by =>
          span(cls := "report__by")("closed by ", showUsernameById(by.some))
        },
        if (r.open)
          postForm(action := routes.Report.process(r.id))(
            submitButton(cls := "button button-thin button-empty")("Close"),
          )
        else
          postForm(action := routes.Report.reopen(r.id))(
            submitButton(cls := "button button-thin button-empty")("Reopen"),
          ),
      ),
      div(cls := "atoms")(
        r.bestAtoms(3).map { atom =>
          div(cls := "atom")(
            span(cls := "head")(
              reportScore(atom.score),
              " ",
              showUsernameById(atom.by.value.some),
              " ",
              momentFromNowOnce(atom.at),
            ),
            p(cls := "text")(shorten(atom.text, 200)),
          )
        },
        r.atoms.size > 3 option i(cls := "more")("And ", r.atoms.size - 3, " more"),
      ),
    )

  def layout(
      filter: String,
      counts: lila.report.Room.Counts,
      streamers: Int,
      appeals: Int,
      puzzles: Int,
      moreJs: Frag = emptyFrag,
  )(
      body: Frag,
  )(implicit ctx: Context) =
    views.html.base.layout(
      title = "Reports",
      moreCss = cssTag("user.mod.report"),
      moreJs = moreJs,
    ) {
      main(cls := "page-menu")(
        views.html.mod.menu("report"),
        div(id := "report_list", cls := "page-menu__content box")(
          div(cls := "header")(
            i(cls := "icon"),
            span(cls := "tabs")(
              isGranted(_.SeeReport) option a(
                href := routes.Report.listWithFilter("all"),
                cls  := List("new" -> (counts.sum > 0), "active" -> (filter == "all")),
              )(
                countTag(counts.sum > 0 option counts.sum),
                "All",
              ),
              isGranted(_.SeeReport) option frag(
                lila.report.Room.all
                  .filter(_ != lila.report.Room.Comm || isGranted(_.Shadowban))
                  .map { room =>
                    a(
                      href := routes.Report.listWithFilter(room.key),
                      cls := List(
                        "new"               -> counts.value.contains(room),
                        "active"            -> (filter == room.key),
                        s"room-${room.key}" -> true,
                      ),
                    )(
                      countTag(counts.get(room)),
                      room.name,
                    )
                  },
              ),
              isGranted(_.Appeals) option a(
                href := routes.Appeal.queue,
                cls := List(
                  "new"    -> (appeals > 0),
                  "active" -> (filter == "appeal"),
                ),
              )(
                countTag(appeals > 0 option appeals),
                "Appeals",
              ),
              (streamers > 0 && isGranted(_.Streamers)) option
                a(href := s"${routes.Streamer.index()}?requests=1", cls := "new")(
                  countTag(streamers),
                  "Streamers",
                ),
              (puzzles > 0 && isGranted(_.Puzzles)) option
                a(href := routes.Puzzle.reportList(1, closed = false), cls := "new")(
                  countTag(puzzles),
                  "Puzzles",
                ),
            ),
          ),
          body,
        ),
      )
    }
}
