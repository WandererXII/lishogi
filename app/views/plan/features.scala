package views
package html.plan

import controllers.routes
import play.api.i18n.Lang

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._

object features {

  def apply(nbGames: Long)(implicit ctx: Context) =
    views.html.base.layout(
      title = trans.features.txt(),
      moreCss = cssTag("misc.feature"),
      openGraph = lila.app.ui
        .OpenGraph(
          title = trans.features.txt(),
          url = s"$netBaseUrl${routes.Plan.features.url}",
          description = trans.everybodyGetsAllFeaturesForFree.txt(),
        )
        .some,
      withHrefLangs = lila.i18n.LangList.All.some,
    ) {
      main(cls := "box box-pad features")(
        table(
          header(h1(dataIcon := Icons.desktop)(trans.website())),
          tbody(
            tr(check)(
              a(href := routes.Tournament.homeDefault(1))(trans.tournaments()),
            ),
            tr(check)(
              a(href := routes.Simul.home)(trans.simultaneousExhibitions()),
            ),
            tr(check)(
              trans.correspondenceShogi(),
            ),
            tr(check)(
              a(href := routes.Article.documentation("minishogi"))(trans.variants()),
            ),
            tr(check)(
              s"${trans.localAnalysis.txt()} - YaneuraOu & Fairy-Stockfish",
            ),
            tr(check)(
              s"${trans.cloudAnalysis.txt()} - YaneuraOu & Fairy-Stockfish",
            ),
            tr(check)(
              a(href := "https://lishogi.org/study")(
                trans.studyMenu(),
              ),
            ),
            tr(check)(
              trans.postGameStudies(),
            ),
            tr(check)(
              a(href := routes.Learn.index)(trans.shogiBasics()),
            ),
            tr(check)(
              a(href := routes.Puzzle.home)(trans.puzzles()),
            ),
            tr(check)(
              a(href := routes.Importer.importGame)(
                trans.importKif(),
                " & ",
                trans.importCsa(),
              ),
            ),
            tr(check)(
              a(href := routes.Search.index(1))(trans.search.advancedSearch()),
              " - ",
              trans.search.searchInXGames
                .pluralTxt(nbGames.min(Int.MaxValue).toInt, nbGames.localize),
            ),
            tr(check)(
              a(href := routes.ForumCateg.index)(trans.forum()),
            ),
            tr(check)(
              a(href := routes.Team.all())(trans.team.teams()),
            ),
            tr(check)(
              trans.availableInNbLanguages.plural(
                lila.i18n.LangList.translated.size,
                a(
                  href := "https://github.com/WandererXII/lishogi/blob/master/CONTRIBUTING.md#help-translating-lishogi",
                )(lila.i18n.LangList.translated.size),
              ),
            ),
            tr(check)(
              strong(trans.patron.noAdsNoSubs()),
            ),
          ),
          tbody(cls := "support")(
            st.tr(cls := "price")(
              th,
              td(cls := "green")("$0"),
              td(a(href := routes.Plan.index, cls := "green button")(trans.patron.donate())),
            ),
          ),
        ),
        p(cls := "explanation")(
          strong(trans.everybodyGetsAllFeaturesForFree()),
          br,
          trans.builtForTheLoveOfShogiNotMoney(),
          br,
          br,
          strong(trans.patron.freeShogi()),
          br,
          if (ctx.isAuth) trans.patron.weRelyOnSupport()
          else trans.patron.donationSupport(),
          a(cls := "button", href := routes.Plan.index)(trans.directlySupportLishogi()),
        ),
      )
    }

  private def header(name: Frag)(implicit lang: Lang) =
    thead(
      st.tr(
        th(name),
        th(trans.patron.freeAccount()),
        th(
          span(dataIcon := Icons.patron, cls := "is text header")(trans.patron.lishogiPatron()),
        ),
      ),
    )

  private def check(implicit lang: Lang) =
    span(dataIcon := Icons.correct, cls := "is is-green text check")(trans.yes())

  private def all(content: Frag) = frag(td(content), td(content))

  private def tr(value: Frag)(text: Frag*) = st.tr(th(text), all(value))

}
