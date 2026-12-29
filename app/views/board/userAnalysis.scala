package views.html.board

import controllers.routes
import play.api.libs.json.JsObject
import play.api.libs.json.Json

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._

object userAnalysis {

  def apply(data: JsObject, pov: lila.game.Pov)(implicit
      ctx: Context,
  ) =
    views.html.base.layout(
      title = trans.analysis.txt(),
      variant = pov.game.variant.some,
      moreCss = frag(
        cssTag("analyse.free"),
        ctx.blind option cssTag("round.nvui"),
      ),
      moreJs = frag(
        ctx.blind option analyseNvuiTag,
        moduleJsTag(
          "analyse",
          Json.obj(
            "mode" -> "analyse",
            "data" -> data,
          ),
        ),
      ),
      csp = defaultCsp.withWebAssembly.some,
      shogiground = false,
      openGraph = lila.app.ui
        .OpenGraph(
          title = trans.analysis.txt(),
          url = s"$netBaseUrl${routes.UserAnalysis.index.url}",
          description = trans.analysisDescription.txt(),
        )
        .some,
      zoomable = true,
      canonicalPath = lila.common.CanonicalPath(routes.UserAnalysis.index).some,
      withHrefLangs = lila.i18n.LangList.All.some,
    ) {
      main(cls := s"analyse ${mainVariantClass(pov.game.variant)}")(
        pov.game.synthetic option st.aside(cls := "analyse__side")(
          views.html.base.bits.mselect(
            "analyse-variant",
            trans.variant.txt(),
            shogi.variant.Variant.all.map { v =>
              views.html.base.bits.MselectItem(
                url = routes.UserAnalysis.parseArg(v.key).url,
                name = variantName(v),
                current = pov.game.variant == v,
                icon = variantIcon(v).some,
              )
            },
          ),
        ),
        div(cls := "analyse__board")(
          div(cls := s"analyse__board-inner main-board ${variantClass(pov.game.variant)}")(
            shogigroundEmpty(pov.game.variant, pov.color),
          ),
        ),
        div(cls := "analyse__tools"),
        div(cls := "analyse__controls"),
      )
    }
}
