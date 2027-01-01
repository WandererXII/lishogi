package views.html.base

import controllers.routes
import play.api.i18n.Lang

import shogi.format.forsyth.Sfen
import shogi.variant.Variant

import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._

object bits {

  case class MselectItem(
      url: String,
      name: String,
      current: Boolean,
      icon: Option[String] = None,
  )

  // site/src/init.ts opens the url of the picked item
  def mselect(id: String, label: String, items: List[MselectItem]) =
    div(cls := "mselect", dataIcon := items.find(_.current).flatMap(_.icon))(
      st.select(
        st.id              := s"mselect-$id",
        cls                := "mselect__select",
        attr("aria-label") := label,
        autocomplete       := "off",
      )(
        items map { item =>
          option(
            value    := item.url,
            dataIcon := item.icon,
            item.current option selected,
          )(item.name)
        },
      ),
    )

  lazy val stage = a(
    href  := "https://lishogi.org",
    style := """
background: #7f1010;
color: #fff;
position: fixed;
bottom: 0;
left: 0;
padding: .5em 1em;
border-top-right-radius: 3px;
z-index: 99;
""",
  )(
    "This is an empty Lishogi preview website, go to lishogi.org instead",
  )

  val connectLinks =
    div(cls := "connect-links")(
      a(href := "https://discord.gg/YFtpMGg3rR", target := "_blank", rel := "nofollow")("Discord"),
      a(href := "https://github.com/WandererXII/lishogi", target := "_blank", rel := "nofollow")(
        "GitHub",
      ),
      a(href := "https://twitter.com/lishogi", target := "_blank", rel := "nofollow")("X (Twitter)"),
    )

  def sfenAnalysisLink(variant: Variant, sfen: Sfen)(implicit lang: Lang) =
    a(href := routes.UserAnalysis.parseArg(s"${variant.key}/${sfen.value.replace(" ", "_")}"))(
      trans.analysis(),
    )

  // a row of .side-meta__info
  def metaRow(label: Frag, value: Frag, klass: String = "") =
    div(cls := klass)(dt(label), dd(value))
}
