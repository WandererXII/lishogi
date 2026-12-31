package views.html.site

import controllers.routes

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.pref.ChuPieceSet
import lila.pref.ClockSoundSet
import lila.pref.KyoPieceSet
import lila.pref.Notations
import lila.pref.PieceSet
import lila.pref.Pref
import lila.pref.PrefStats
import lila.pref.SoundSet
import lila.pref.Theme

object prefStats {

  import PrefStats._
  import trans.preferences._

  private case class Item(name: String, share: Share, isDefault: Boolean)

  def apply(stats: PrefStats)(implicit ctx: Context) =
    documentation.layout(
      title = popularPreferences.txt(),
      active = "preferences",
      contentCls = "page box box-pad pref-stats",
      moreCss = cssTag("misc.pref-stats"),
      moreJs = emptyFrag,
      openGraph = lila.app.ui
        .OpenGraph(
          title = popularPreferences.txt(),
          url = s"$netBaseUrl${routes.Main.prefStats.url}",
          description = popularPreferencesIntro.txt(activeMonths),
        )
        .some,
    )(
      frag(
        h1(popularPreferences()),
        p(cls := "pref-stats__intro")(popularPreferencesIntro(activeMonths)),
        if (stats.isEmpty) p(popularPreferencesEmpty())
        else charts(stats),
      ),
    )

  private def charts(stats: PrefStats)(implicit ctx: Context) = {
    def items(chart: Chart, name: String => String) =
      stats(chart).map { s => Item(name(s.value), s, chart.default has s.value) }

    def bars(chart: Chart, title: String, mod: String = "")(name: String => String) =
      barChart(title, items(chart, name), mod)(_ => none)

    def pieces(chart: Chart, title: String, dir: String, mod: String = "")(
        sets: String => PieceSet,
    ) =
      barChart(title, items(chart, sets(_).name), s"pieces $mod") { value =>
        thumbnail(assetUrl(s"piece-css/$dir/preview/$value.svg")).some
      }

    def split(chart: Chart, title: String)(choices: List[(Int, String)]) =
      splitChart(
        title,
        items(
          chart,
          v => choices.collectFirst { case (choice, n) if choice.toString == v => n } | v,
        ),
      )

    def soundName(s: SoundSet) = if (ctx.lang.language == "ja") s.jaName else s.enName

    frag(
      barChart(
        trans.boardTheme.txt(),
        items(BoardTheme, v => if (v == "custom") trans.customTheme.txt() else Theme(v).name),
        "boards wide",
      ) { value =>
        if (value == "custom") span(cls := "pref-bars__custom").some
        else thumbnail(staticUrl(s"images/boards/thumbnails/$value.png")).some
      },
      pieces(Pieces, trans.pieceSet.txt(), "standard", "wide")(PieceSet(_)),
      div(cls := "pref-stats__grid")(
        pieces(ChuPieces, s"${trans.pieceSet.txt()} (${trans.chushogi.txt()})", "chushogi")(
          ChuPieceSet(_),
        ),
        pieces(KyoPieces, s"${trans.pieceSet.txt()} (${trans.kyotoshogi.txt()})", "kyotoshogi")(
          KyoPieceSet(_),
        ),
      ),
      bars(Language, trans.language.txt(), "wide")(langName),
      div(cls := "pref-stats__grid")(
        bars(MoveNotation, trans.notationSystem.txt())(notationName),
        bars(BgTheme, trans.background.txt())(backgroundName),
        bars(Sound, trans.sound.txt())(v => soundName(SoundSet(v))),
        bars(ClockSound, clockSound.txt())(v => soundName(ClockSoundSet(v))),
      ),
      div(cls := "pref-stats__grid thirds")(
        split(Coords, boardCoordinates.txt())(translatedBoardCoordinateChoices),
        split(ColorName, sideNames.txt())(
          translatedColorNameChoices.map {
            case (Pref.ColorName.LANG, _) => Pref.ColorName.LANG -> sideNamesByLanguage.txt()
            case choice                   => choice
          },
        ),
        split(MoveEvent, movingPieces.txt())(
          translatedMoveEventChoices.map {
            case (Pref.MoveEvent.BOTH, _) => Pref.MoveEvent.BOTH -> clickOrDrag.txt()
            case choice                   => choice
          },
        ),
      ),
      p(cls := "pref-stats__note")(popularPreferencesNote(s"${minPercent.toInt}%")),
    )
  }

  private def thumbnail(url: String) = img(src := url, alt := "", attr("loading") := "lazy")

  private def barChart(title: String, items: List[Item], mod: String)(
      icon: String => Option[Frag],
  )(implicit ctx: Context) =
    items.nonEmpty option {
      st.section(cls := s"pref-stats__chart $mod")(
        h2(title),
        ol(cls := "pref-bars")(
          items.map { item =>
            li(
              icon(item.share.value).map(span(cls := "pref-bars__icon")(_)),
              itemName(item),
              strong(percent(item)),
              span(cls := "pref-bars__bar")(span(style := s"width:${item.share.percent}%")),
            )
          },
        ),
      )
    }

  private def splitChart(title: String, items: List[Item])(implicit ctx: Context) =
    items.nonEmpty option st.section(cls := "pref-stats__chart")(
      h2(title),
      div(cls := "pref-split", aria.hidden := "true")(
        items.map { item => span(style := s"width:${item.share.percent}%") },
      ),
      ol(cls := "pref-split__legend")(
        items.map { item => li(itemName(item), strong(percent(item))) },
      ),
    )

  private def itemName(item: Item)(implicit ctx: Context) =
    span(cls := "pref-stats__name")(
      item.name,
      item.isDefault option frag(" ", small(defaultOption())),
    )

  private def percent(item: Item) =
    "%.1f%%".formatLocal(java.util.Locale.ROOT, item.share.percent)

  private def notationName(value: String)(implicit ctx: Context) =
    value.toIntOption.flatMap(Notations.allByIndex.get).fold(value) {
      case Notations.western       => s"${westernNotation.txt()} (76)"
      case Notations.westernEngine => s"${westernNotation.txt()} (7f)"
      case Notations.kawasaki      => kitaoKawasakiNotation.txt()
      case Notations.japanese      => japaneseNotation.txt()
      case Notations.kif           => kifNotation.txt()
      case Notations.usi           => "USI"
      case Notations.yorozuya      => yorozuyaNotation.txt()
      case n                       => n.toString
    }

  private def backgroundName(value: String)(implicit ctx: Context) =
    value match {
      case "system"    => trans.systemBackground.txt()
      case "dark"      => trans.dark.txt()
      case "light"     => trans.light.txt()
      case "dark-new"  => s"${trans.dark.txt()} (BETA)"
      case "light-new" => s"${trans.light.txt()} (BETA)"
      case "transp"    => trans.transparent.txt()
      case "custom"    => trans.custom.txt()
      case v           => v
    }
}
