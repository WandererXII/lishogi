package views.html.simul

import controllers.routes
import play.api.libs.json.Json

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.common.paginator.Paginator
import lila.simul.Simul

object home {

  def apply(
      pendings: List[Simul],
      opens: List[Simul],
      starteds: List[Simul],
      finisheds: Paginator[Simul],
  )(implicit ctx: Context) =
    views.html.base.layout(
      moreCss = cssTag("simul.list"),
      moreJs = frag(
        infiniteScrollTag,
        moduleJsTag("simul.home", Json.obj()),
      ),
      title = trans.simultaneousExhibitions.txt(),
      openGraph = lila.app.ui
        .OpenGraph(
          title = trans.simultaneousExhibitions.txt(),
          url = s"$netBaseUrl${routes.Simul.home}",
          description = trans.aboutSimul.txt(),
        )
        .some,
      withHrefLangs = lila.i18n.LangList.All.some,
    ) {
      main(cls := "simul-list box")(
        div(cls := "box__top")(
          h1(trans.simultaneousExhibitions()),
          ctx.isAuth option div(cls := "box__top__actions")(
            a(
              href     := routes.Simul.form,
              cls      := "button button-green text",
              dataIcon := Icons.createNew,
            )(trans.hostANewSimul()),
          ),
        ),
        div(cls := "simul-list__about")(
          p(trans.aboutSimul(), " ", trans.aboutSimulRules()),
          p(trans.aboutSimulSettings()),
        ),
        div(cls := "simul-list__content")(
          homeInner(pendings, opens, starteds, finisheds),
        ),
      )
    }

  def finished(finisheds: Paginator[Simul])(implicit ctx: Context) =
    views.html.base.layout(
      moreCss = cssTag("simul.list"),
      moreJs = infiniteScrollTag,
      title = s"${trans.simultaneousExhibitions.txt()} - ${trans.finished.txt()}",
    ) {
      main(cls := "simul-list box")(
        div(cls := "box__top")(
          h1(a(href := routes.Simul.home)(trans.simultaneousExhibitions())),
        ),
        homeInner.finishedSection(finisheds),
      )
    }
}
