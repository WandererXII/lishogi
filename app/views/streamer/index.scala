package views.html.streamer

import controllers.routes

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.common.paginator.Paginator

object index {

  import trans.streamer._

  private val dataDedup = attr("data-dedup")

  def apply(
      live: List[lila.streamer.Streamer.WithUserAndStream],
      pager: Paginator[lila.streamer.Streamer.WithUser],
      requests: Boolean,
  )(implicit ctx: Context) = {

    val title = if (requests) "Streamer approval requests" else lishogiStreamers.txt()

    def widget(s: lila.streamer.Streamer.WithUserAndStream) =
      frag(
        if (requests) a(href := s"${routes.Streamer.edit}?u=${s.user.username}", cls := "overlay")
        else
          bits.redirectLink(s.user.username, s.stream.isDefined.some)(cls := "overlay"),
        s.stream.isDefined option span(cls := "ribbon")(span(trans.streamer.live())),
        bits.pic(s),
        bits.overview(s),
      )

    views.html.base.layout(
      title = title,
      moreCss = cssTag("misc.streamer.list"),
      moreJs = infiniteScrollTag,
    ) {
      main(cls := "page-menu")(
        bits.menu(if (requests) "requests" else "index", none)(ctx)(cls := " page-menu__menu"),
        div(cls := "page-menu__content box streamer-list")(
          h1(dataIcon := Icons.mic, cls := "text")(title),
          !requests option div(cls := "list live")(
            live.map { s =>
              st.article(cls := "streamer")(widget(s))
            },
          ),
          (live.isEmpty && pager.currentPageResults.isEmpty) option
            p(cls := "none-yet box__pad")(trans.study.noneYet()),
          div(cls := "list infinitescroll")(
            (live.size % 2 != 0) option div(cls := "none"),
            pager.currentPageResults.map { s =>
              st.article(cls := "streamer paginated", dataDedup := s.streamer.id.value)(
                widget(lila.streamer.Streamer.WithUserAndStream(s.streamer, s.user, none)),
              )
            },
            pagerNext(
              pager,
              np =>
                addQueryParameter(
                  addQueryParameter(routes.Streamer.index().url, "page", np),
                  "requests",
                  if (requests) 1 else 0,
                ),
            ).map {
              frag(_, div(cls := "none")) // don't break the even/odd CSS flow
            },
          ),
        ),
      )
    }
  }
}
