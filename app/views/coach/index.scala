package views.html
package coach

import controllers.routes
import play.api.i18n.Lang

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.common.paginator.Paginator
import lila.i18n.LangList

object index {

  import trans.coach._

  def apply(
      pager: Paginator[lila.coach.Coach.WithUser],
      lang: Option[Lang],
      order: lila.coach.CoachPager.Order,
      langCodes: Set[String],
  )(implicit
      ctx: Context,
  ) =
    views.html.base.layout(
      title = trans.coaches.txt(),
      moreCss = cssTag("misc.coach"),
      moreJs = infiniteScrollTag,
    ) {
      val langSelections = ("all", trans.allLanguages.txt()) :: lila.i18n.I18nLangPicker
        .sortFor(
          (LangList.translatedPopular ++ LangList.untranslated.keys.toList.sortBy(_.code))
            .filter(l => langCodes(l.code)),
          ctx.req,
        )
        .map { l =>
          l.code -> LangList.name(l)
        }
      main(cls := "coach-list coach-full-page")(
        st.aside(cls := "coach-list__side coach-side")(
          p(
            becomeACoach(),
            br,
            sendApplication(contactEmailLink),
            br,
            br,
            lishogiOnlyFeatures(),
            br,
            lishogiNoFees(),
          ),
        ),
        div(cls := "coach-list__main coach-main box")(
          div(cls := "box__top")(
            h1(trans.coaches()),
            div(cls := "box__top__actions")(
              views.html.base.bits.mselect(
                "coach-lang",
                lang.fold(trans.allLanguages.txt())(LangList.name),
                langSelections
                  .map { case (code, name) =>
                    a(
                      href := routes.Coach.search(code, order.key),
                      cls  := (code == lang.fold("all")(_.code)).option("current"),
                    )(name)
                  },
              ),
              views.html.base.bits.mselect(
                "coach-sort",
                order.name.txt(),
                lila.coach.CoachPager.Order.all map { o =>
                  a(
                    href := routes.Coach.search(lang.fold("all")(_.code), o.key),
                    cls  := (order == o).option("current"),
                  )(
                    o.name(),
                  )
                },
              ),
            ),
          ),
          pager.currentPageResults.isEmpty option
            p(cls := "none-yet box__pad")(trans.study.noneYet()),
          div(cls := "list infinitescroll")(
            pager.currentPageResults.map { c =>
              st.article(cls := "coach-widget paginated", attr("data-dedup") := c.coach.id.value)(
                widget(c, link = true),
              )
            },
            pagerNext(
              pager,
              np =>
                addQueryParameter(
                  routes.Coach.search(lang.fold("all")(_.code), order.key).url,
                  "page",
                  np,
                ),
            ).map {
              frag(_, div(cls := "none")) // don't break the even/odd CSS flow
            },
          ),
        ),
      )
    }
}
