package views
package html.puzzle

import controllers.routes
import play.api.libs.json.Json

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.puzzle.PuzzleDashboard
import lila.puzzle.PuzzleTheme
import lila.user.User

object dashboard {

  private val baseClass   = "puzzle-dashboard"
  private val metricClass = s"${baseClass}__metric"
  private val themeClass  = s"${baseClass}__theme"

  def home(user: User, dashOpt: Option[PuzzleDashboard], days: Int)(implicit ctx: Context) =
    dashboardLayout(
      user = user,
      days = days,
      path = "dashboard",
      title =
        if (ctx is user) trans.puzzle.puzzleDashboard.txt()
        else s"${user.username} - ${trans.puzzle.puzzleDashboard.txt()}",
      subtitle = trans.puzzle.puzzleDashboardSubtitle.txt(),
      dashOpt = dashOpt,
      moreJs = dashOpt.filter(hasRadar) ?? { dash =>
        val mostPlayed = dash.mostPlayed.sortBy { case (key, _) =>
          PuzzleTheme(key).name.txt()
        }
        frag(
          chartTag,
          moduleJsTag(
            "chart.puzzle-dashboard",
            Json
              .obj(
                "radar" -> Json.obj(
                  "labels" -> mostPlayed.map { case (key, _) =>
                    PuzzleTheme(key).name.txt()
                  },
                  "datasets" -> Json.arr(
                    Json.obj(
                      "label" -> trans.performance.txt(),
                      "data" -> mostPlayed.map { case (_, results) =>
                        results.performance
                      },
                    ),
                  ),
                ),
              ),
          ),
        )
      },
    ) { dash =>
      div(cls := s"${baseClass}__global")(
        metricsOf(user, days, PuzzleTheme.mix.key, dash.global),
        hasRadar(dash) option
          div(cls := s"${baseClass}_wrap")(
            canvas(cls := s"${baseClass}__radar"),
          ),
      ).some
    }

  private def hasRadar(dash: PuzzleDashboard) = dash.mostPlayed.sizeIs > 2

  def improvementAreas(user: User, dashOpt: Option[PuzzleDashboard], days: Int)(implicit
      ctx: Context,
  ) =
    dashboardLayout(
      user = user,
      days = days,
      "improvementAreas",
      title =
        if (ctx is user) trans.puzzle.improvementAreas.txt()
        else s"${user.username} - ${trans.puzzle.improvementAreas.txt()}",
      subtitle = trans.puzzle.improvementAreasSubtitle.txt(),
      dashOpt = dashOpt,
    ) { dash =>
      dash.weakThemes.nonEmpty option themeSelection(user, days, dash.weakThemes)
    }

  def strengths(user: User, dashOpt: Option[PuzzleDashboard], days: Int)(implicit ctx: Context) =
    dashboardLayout(
      user = user,
      days = days,
      "strengths",
      title =
        if (ctx is user) trans.puzzle.strengths.txt()
        else s"${user.username} - ${trans.puzzle.strengths.txt()}",
      subtitle = trans.puzzle.strengthsSubtitle.txt(),
      dashOpt = dashOpt,
    ) { dash =>
      dash.strongThemes.nonEmpty option themeSelection(user, days, dash.strongThemes)
    }

  private def dashboardLayout(
      user: User,
      days: Int,
      path: String,
      title: String,
      subtitle: String,
      dashOpt: Option[PuzzleDashboard],
      moreJs: Frag = emptyFrag,
  )(
      body: PuzzleDashboard => Option[Frag],
  )(implicit ctx: Context) =
    views.html.base.layout(
      title = title,
      moreCss = cssTag("puzzle.dashboard"),
      moreJs = moreJs,
    )(
      main(cls := "page-menu")(
        bits.pageMenu(path, days, user.some),
        div(cls := s"page-menu__content box box-pad $baseClass")(
          div(cls := "box__top")(
            h1(
              title,
              strong(subtitle),
            ),
            views.html.base.bits.mselect(
              "puzzle-days",
              trans.insights.period.txt(),
              PuzzleDashboard.dayChoices map { d =>
                views.html.base.bits.MselectItem(
                  url =
                    s"${routes.Puzzle.dashboard(d, path)}${!(ctx is user) ?? s"?u=${user.username}"}",
                  name = trans.nbDays.pluralSameTxt(d),
                  current = d == days,
                )
              },
            ),
          ),
          dashOpt.flatMap(body) |
            div(cls := s"${baseClass}__empty")(
              if (ctx is user)
                a(href := routes.Puzzle.home)(
                  if (dashOpt.isDefined) trans.puzzle.playMorePuzzles()
                  else trans.puzzle.playPuzzlesFirst(),
                )
              else trans.puzzle.nothingToShow(),
            ),
        ),
      ),
    )

  private def themeSelection(
      user: User,
      days: Int,
      themes: List[(PuzzleTheme.Key, PuzzleDashboard.Results)],
  )(implicit ctx: Context) =
    themes.map { case (key, results) =>
      div(cls := themeClass)(
        div(cls := s"${themeClass}__meta")(
          h3(cls := s"${themeClass}__name")(
            a(href := routes.Puzzle.show(key.value))(PuzzleTheme(key).name()),
          ),
          p(cls := s"${themeClass}__description")(PuzzleTheme(key).description()),
        ),
        metricsOf(user, days, key, results),
      )
    }

  private def metricsOf(
      user: User,
      days: Int,
      theme: PuzzleTheme.Key,
      results: PuzzleDashboard.Results,
  )(implicit ctx: Context) =
    div(cls := s"${baseClass}__metrics")(
      div(cls := s"$metricClass $metricClass--played")(
        strong(results.nb.localize),
        span(trans.puzzle.metricPlayed()),
      ),
      div(cls := s"$metricClass $metricClass--perf")(
        strong(results.performance, results.unclear ?? "?"),
        span(trans.puzzle.metricPerformance()),
      ),
      div(
        cls   := s"$metricClass $metricClass--win",
        style := s"--first:${results.firstWinPercent}%;--win:${results.winPercent}%",
      )(
        strong(s"${results.winPercent}%"),
        span(trans.puzzle.metricSolved()),
      ),
      // replaying always uses the viewer's own puzzles
      if (results.canReplay && !ctx.is(user))
        div(cls := metricClass)(
          strong(results.unfixed),
          span(trans.puzzle.metricToReplay()),
        )
      else
        a(
          cls  := s"$metricClass $metricClass--fix",
          href := results.canReplay.option(routes.Puzzle.replay(days, theme.value).url),
        )(
          results.canReplay option span(cls := s"$metricClass--fix__text")(
            strong(results.unfixed),
            span(trans.puzzle.metricToReplay()),
          ),
          iconTag(if (results.canReplay) Icons.play else Icons.correct),
        ),
    )
}
