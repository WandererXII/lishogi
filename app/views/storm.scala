package views.html

import controllers.routes
import play.api.libs.json._

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.common.paginator.Paginator
import lila.storm.StormDay
import lila.storm.StormHigh
import lila.user.User

object storm {

  def home(data: JsObject, pref: JsObject, high: Option[StormHigh], available: Boolean)(implicit
      ctx: Context,
  ) =
    views.html.base.layout(
      moreCss = cssTag("storm"),
      moreJs = available option moduleJsTag(
        "storm",
        Json.obj(
          "data" -> data,
          "pref" -> pref,
        ),
      ),
      title = "Tsume Storm",
      zoomable = true,
      shogiground = false,
      withHrefLangs = lila.i18n.LangList.All.some,
    ) {
      main(
        if (available)
          div(cls := "storm storm-app storm--play")(
            div(cls := "storm__board main-board"),
            div(cls := "storm__side"),
          )
        else
          div(cls := "storm storm--reload box box-pad")(
            i(dataIcon := Icons.storm),
            p(trans.storm.noPuzzlesAvailable()),
            a(cls := "button", href := routes.Storm.home)(trans.retry()),
          ),
        high map { h =>
          frag(
            div(cls := "storm-play-scores")(
              span(trans.storm.highscores()),
              a(href := routes.Storm.dashboard())(trans.storm.viewBestRuns(), " »"),
            ),
            div(cls := "storm-dashboard__high__periods")(
              renderHigh(h),
            ),
          )
        },
        div(cls := "storm__about__link")(
          a(href := routes.Article.page("storm"))(trans.aboutX("Tsume Storm")),
        ),
      )
    }

  private def renderHigh(high: StormHigh)(implicit ctx: Context) =
    frag(
      List(
        (high.allTime, trans.storm.allTime()),
        (high.month, trans.nbDays.pluralSame(30)),
        (high.week, trans.nbDays.pluralSame(7)),
        (high.day, trans.today()),
      ).map { case (value, name) =>
        div(cls := "storm-dashboard__high__period")(
          strong(value),
          span(name),
        )
      },
    )

  private val numberTag = tag("number")

  def dashboard(user: User, history: Paginator[StormDay], high: StormHigh)(implicit ctx: Context) =
    views.html.base.layout(
      title = s"${user.username} Tsume Storm",
      moreCss = frag(cssTag("storm.dashboard")),
      moreJs = infiniteScrollTag,
    )(
      main(cls := "storm-dashboard page-small")(
        div(cls := "storm-dashboard__high box box-pad")(
          h1(
            !ctx.is(user) option frag(
              showUsername(user),
              " - ",
            ),
            "Tsume Storm - ",
            trans.storm.highscores(),
          ),
          div(cls := "storm-dashboard__high__periods highlight-alltime")(
            renderHigh(high),
          ),
        ),
        a(cls := "storm-play-again button", href := routes.Storm.home)(trans.storm.playAgain()),
        div(cls := "storm-dashboard__history box")(
          table(cls := "slist slist-pad")(
            thead(
              tr(
                th(trans.storm.bestRunOfDay()),
                th(trans.storm.score()),
                th(trans.storm.moves()),
                th(trans.storm.accuracy()),
                th(trans.storm.combo()),
                th(trans.storm.time()),
                th(trans.storm.highestSolved()),
                th(trans.storm.runs()),
              ),
            ),
            tbody(cls := "infinitescroll")(
              history.currentPageResults.map { day =>
                tr(cls := "paginated")(
                  td(showDate(day.day.toDate)),
                  td(numberTag(cls := "score")(day.score)),
                  td(numberTag(day.moves)),
                  td(numberTag(f"${day.accuracyPercent}%1.1f"), "%"),
                  td(numberTag(day.combo)),
                  td(numberTag(day.time), "s"),
                  td(numberTag(day.highest)),
                  td(numberTag(day.runs)),
                )
              },
              pagerNextTable(
                history,
                np =>
                  addQueryParameter(
                    if (ctx is user) routes.Storm.dashboard().url
                    else routes.Storm.dashboardOf(user.username).url,
                    "page",
                    np,
                  ),
              ),
            ),
          ),
        ),
      ),
    )

}
