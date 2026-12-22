package views.html.report

import controllers.routes

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.report.Report.WithSuspect

object list {

  def apply(
      reports: List[lila.report.Report.WithSuspect],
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
            th("Report"),
            th("By"),
            th,
          ),
        ),
        tbody(
          reports.map {
            case WithSuspect(r, sus, _) if !r.isComm || isGranted(_.Shadowban) =>
              tr(cls := List("new" -> r.open))(
                td(
                  reportScore(r.score),
                  strong(r.reason.name.capitalize),
                  br,
                  showUsername(sus.user, withModLink = true),
                  br,
                  p(cls := "perfs")(showBestPerfs(sus.user, 2)),
                  views.html.user.mod.userMarks(sus.user, none),
                ),
                td(cls := "atoms")(
                  r.bestAtoms(3).map { atom =>
                    div(cls := "atom")(
                      span(cls := "head")(
                        reportScore(atom.score),
                        " ",
                        showUsernameById(atom.by.value.some),
                        " ",
                        momentFromNowOnce(atom.at),
                      ),
                      p(
                        cls := List(
                          "text"  -> true,
                          "large" -> (atom.text.size > 100 || atom.text.linesIterator.size > 3),
                        ),
                      )(shorten(atom.text, 200)),
                    )
                  },
                  r.atoms.size > 3 option i(cls := "more")("And ", (r.atoms.size - 3), " more"),
                ),
                td(
                  r.inquiry match {
                    case None =>
                      frag(
                        if (r.processedBy.isDefined)
                          postForm(
                            action := s"${routes.Report.inquiry(r.id)}?reopen=1",
                            cls    := "reopen",
                          )(
                            submitButton(dataIcon := Icons.play, cls := "text button")(
                              "Reopen",
                            ),
                          )
                        else
                          postForm(action := routes.Report.inquiry(r.id), cls := "inquiry")(
                            submitButton(dataIcon := Icons.play, cls := "button"),
                          ),
                        r.open option postForm(
                          action := routes.Report.process(r.id),
                          cls    := "cancel",
                        )(
                          submitButton(cls := "button button-thin button-empty")("Dismiss"),
                        ),
                      )
                    case Some(inquiry) =>
                      frag(
                        "Open by ",
                        showUsernameById(inquiry.mod.some),
                      )
                  },
                ),
              )
            case _ => emptyFrag
          },
        ),
      ),
    )

  def layout(
      filter: String,
      counts: lila.report.Room.Counts,
      streamers: Int,
      appeals: Int,
      puzzles: Int,
  )(
      body: Frag,
  )(implicit ctx: Context) =
    views.html.base.layout(
      title = "Reports",
      moreCss = cssTag("user.mod.report"),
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
