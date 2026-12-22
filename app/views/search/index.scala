package views.html.search

import controllers.routes
import play.api.data.Form

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.common.paginator.Paginator

object index {

  import trans.search._

  def apply(form: Form[_], paginator: Option[Paginator[lila.game.Game]] = None, nbGames: Long)(
      implicit ctx: Context,
  ) = {
    val commons      = bits of form
    val nbGamesCount = nbGames.min(Int.MaxValue).toInt
    import commons._
    views.html.base.layout(
      title = searchInXGames.pluralTxt(nbGamesCount, nbGames.localize),
      moreCss = cssTag("misc.search"),
      moreJs = frag(
        jsTag("misc.search"),
        flatpickrTag,
        infiniteScrollTag,
      ),
    ) {
      main(cls := "box page-small search")(
        h1(advancedSearch()),
        st.form(
          rel    := "nofollow",
          cls    := "box__pad search__form",
          action := s"${routes.Search.index()}#results",
          method := "GET",
        )(dataReqs)(
          globalError(form),
          table(
            tr(
              th(label(trans.players())),
              td(cls := "usernames")(List("a", "b").map { p =>
                div(cls := "half")(form3.input(form("players")(p))(tpe := "text"))
              }),
            ),
            colors(hide = true),
            winner(hide = true),
            loser(hide = true),
            rating,
            hasAi,
            aiLevel,
            source,
            perf,
            mode,
            turns,
            duration,
            clockTime,
            clockIncrement,
            clockByoyomi,
            status,
            winnerColor,
            date,
            sort,
            analysed,
            tr(
              th,
              td(cls := "action")(
                submitButton(cls := "button")(trans.search.search()),
                div(cls := "wait")(
                  i(cls := "ddloader"),
                  searchInXGames.plural(nbGamesCount, nbGames.localize),
                ),
              ),
            ),
          ),
        ),
        div(cls := "search__result", id := "results")(
          paginator.map { pager =>
            val permalink =
              a(cls := "permalink", href := routes.Search.index(), rel := "nofollow")(
                trans.search.permalink(),
              )
            if (pager.nbResults > 0)
              frag(
                div(cls := "search__status box__pad")(
                  strong(xGamesFound.plural(pager.nbResults, pager.nbResults.localize)),
                  " - ",
                  permalink,
                ),
                div(cls := "search__rows")(
                  pagerNext(pager, np => routes.Search.index(np).url),
                  views.html.game.widgets(pager.currentPageResults),
                ),
              )
            else
              div(cls := "search__status box__pad")(
                strong(xGamesFound(0)),
                " - ",
                permalink,
              )
          },
        ),
      )
    }
  }
}
