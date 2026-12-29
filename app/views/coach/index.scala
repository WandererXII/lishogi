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
      langCodes: Set[String],
  )(implicit
      ctx: Context,
  ) =
    views.html.base.layout(
      title = trans.coaches.txt(),
      moreCss = cssTag("misc.coach"),
      moreJs = infiniteScrollTag,
    ) {
      val langSelections = (none[String], trans.allLanguages.txt()) :: lila.i18n.I18nLangPicker
        .sortFor(
          (LangList.translatedPopular ++ LangList.untranslated.keys.toList.sortBy(_.code))
            .filter(l => langCodes(l.code)),
          ctx.req,
        )
        .map { l =>
          l.code.some -> LangList.name(l)
        }
      main(cls := "page-menu")(
        st.aside(cls := "page-menu__menu coach-list__side")(
          st.nav(cls := "subnav")(
            a(cls := "active", href := routes.Coach.all())(trans.coaches()),
            isGranted(_.Coach) option a(href := routes.Coach.edit)(editMyCoachProfile()),
          ),
          div(cls := "coach-list__about")(
            !isGranted(_.Coach) option p(
              becomeACoach(),
              " ",
              sendApplication(contactEmailLink),
            ),
            p(lishogiOnlyFeatures()),
            p(lishogiNoFees()),
          ),
        ),
        div(cls := "page-menu__content box coach-list")(
          div(cls := "box__top")(
            h1(trans.coaches()),
            div(cls := "box__top__actions")(
              views.html.base.bits.mselect(
                "coach-lang",
                trans.language.txt(),
                langSelections
                  .map { case (code, name) =>
                    views.html.base.bits.MselectItem(
                      url = routes.Coach.all(code).url,
                      name = name,
                      current = code == lang.map(_.code),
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
                  routes.Coach.all(lang.map(_.code)).url,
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
