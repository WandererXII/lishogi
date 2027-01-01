package views.html.site

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._

object lag {

  import trans.lag._

  def apply()(implicit ctx: Context) =
    help.layout(
      title = isLishogiLagging.txt(),
      active = "lag",
      moreCss = cssTag("chart.lag"),
      moreJs = frag(
        chartTag,
        jsTag("chart.lag"),
      ),
    ) {
      main(cls := "box box-pad lag")(
        h1(isLishogiLagging()),
        p(cls := "answer")(
          span(cls := "waiting")(measurementInProgressThreeDot()),
          span(cls := "nope-nope none")(noAndYourNetworkIsGood()),
          span(cls := "nope-yep none")(noAndYourNetworkIsBad()),
          span(cls := "yep none")(yesItWillBeFixedSoon()),
        ),
        p(cls := "intro")(andNowTheLongAnswerLagComposedOfTwoValues()),
        div(cls := "sections")(
          gauge(
            "server",
            lishogiServerLatency(),
            serverLatencyInMs(),
            lishogiServerLatencyExplanation(),
          ),
          gauge(
            "network",
            networkBetweenLishogiAndYou(),
            pingInMs(),
            networkBetweenLishogiAndYouExplanation(),
          ),
        ),
        p(cls := "tip")(youCanFindTheseValuesAtAnyTimeByClickingOnYourUsername()),
        h2(lagCompensation()),
        p(lagCompensationExplanation()),
      )
    }

  private def gauge(name: String, title: Frag, unit: Frag, explanation: Frag) =
    st.section(cls := name)(
      h2(title),
      div(
        div(cls := "meter")(
          canvas,
          strong(cls := "value")("–"),
        ),
        div(cls := "unit")(unit),
      ),
      p(explanation),
    )
}
