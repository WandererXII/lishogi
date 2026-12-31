package views.html.analyse

import controllers.routes
import play.api.i18n.Lang
import play.api.libs.json.Json
import views.html.analyse.bits.dataPanel

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.game.Game
import lila.game.Pov
import lila.socket.Socket.SocketVersion

object replay {

  private[analyse] def titleOf(pov: Pov)(implicit lang: Lang) =
    s"${playerText(pov.game.sentePlayer)} vs ${playerText(pov.game.gotePlayer)}: ${trans.analysis.txt()}"

  private def tabLabel(name: Frag) = span(cls := "tabs-horiz__label")(name)

  private def copyButton(inputId: String)(implicit lang: Lang) =
    button(
      tpe      := "button",
      cls      := "copy",
      title    := trans.study.copyToClipboard.txt(),
      dataRel  := inputId,
      dataIcon := Icons.copy,
    )

  def apply(
      pov: Pov,
      data: play.api.libs.json.JsObject,
      socketVersion: SocketVersion,
      kif: String,
      analysis: Option[lila.analyse.Analysis],
      analysisStarted: Boolean,
      simul: Option[lila.simul.Simul],
      userTv: Option[lila.user.User],
      chatOption: Option[lila.chat.Chat.Game],
      bookmarked: Boolean,
      userPlayer: Option[lila.game.Player],
  )(implicit ctx: Context) = {

    import pov._

    val chatJson = chatOption map { c =>
      views.html.chat.gameJson(
        gameChat = c,
        game = game,
      )
    }

    bits.layout(
      title = titleOf(pov),
      variant = pov.game.variant.some,
      moreCss = frag(
        cssTag("analyse.round"),
        ctx.blind option cssTag("round.nvui"),
      ),
      moreJs = frag(
        ctx.blind option analyseNvuiTag,
        moduleJsTag(
          "analyse",
          Json.obj(
            "mode"          -> "replay",
            "data"          -> data,
            "socketVersion" -> socketVersion.value,
            "userId"        -> ctx.userId,
            "playerId"      -> userPlayer.map(_.id),
            "chat"          -> chatJson,
          ),
        ),
      ),
      openGraph = povOpenGraph(pov).some,
    )(
      frag(
        main(
          cls := s"analyse mode-replay ${mainVariantClass(pov.game.variant)} ${(pov.game.hasClock || pov.game.players
              .exists(p => p.isAi || p.hasUser || p.name.exists(_ != "?"))) ?? " has-player-bars"}",
        )(
          st.aside(cls := "analyse__side")(
            views.html.game
              .side(
                pov,
                tour = none,
                simul = simul,
                userTv = userTv,
                analysis = true,
                bookmarked = bookmarked,
              ),
            chatOption.map(_ => views.html.chat.frag),
          ),
          div(cls := "analyse__board")(
            div(cls := s"analyse__board-inner main-board ${variantClass(pov.game.variant)}")(
              shogigroundEmpty(pov.game.variant, pov.color),
            ),
          ),
          div(cls := "analyse__tools")(div(cls := "ceval")),
          div(cls := "analyse__controls"),
          if (ctx.blind)
            div(cls := "blind-content none")(
              h2(trans.export()),
              a(
                href := s"${routes.Game.exportOne(game.id)}",
              )(trans.kif()),
              pov.game.variant.standard option a(
                href := s"${routes.Game.exportOne(game.id)}?csa=1",
              )(trans.csa()),
            )
          else
            frag(
              div(cls := "analyse__underboard")(
                div(cls := "analyse__underboard__menu tabs-horiz")(
                  game.analysable option
                    span(
                      cls       := "computer-analysis",
                      dataPanel := "computer-analysis",
                      title     := trans.computerAnalysis.txt(),
                      dataIcon  := Icons.barChart,
                    )(tabLabel(trans.computerAnalysis())),
                  (!game.isNotationImport && game.plies > 3 &&
                    (game.hasClock || game.corresMoveTimes.exists(_.exists(_.isDefined)))) option
                    span(
                      dataPanel := "move-times",
                      title     := trans.moveTimes.txt(),
                      dataIcon  := Icons.clock,
                    )(tabLabel(trans.moveTimes())),
                  span(
                    dataPanel := "game-export",
                    title     := trans.export.txt(),
                    dataIcon  := Icons.share,
                  )(tabLabel(trans.export())),
                ),
                div(cls := "analyse__underboard__panels")(
                  game.analysable option div(cls := "computer-analysis")(
                    if (analysis.isDefined || analysisStarted)
                      div(id := "acpl-chart-container")(canvas(id := "acpl-chart"))
                    else
                      postForm(
                        cls    := s"future-game-analysis${ctx.isAnon ?? " must-login"}",
                        action := routes.Analyse.requestAnalysis(gameId),
                      )(
                        submitButton(cls := "button text")(
                          span(cls := "is3 text", dataIcon := Icons.barChart)(
                            trans.requestAComputerAnalysis(),
                          ),
                        ),
                      ),
                  ),
                  div(cls := "move-times")(
                    (game.plies > 1 && !game.isNotationImport) option div(
                      id := "movetimes-chart-container",
                    )(
                      canvas(id := "movetimes-chart"),
                    ),
                  ),
                  div(cls := "game-export")(
                    div(cls := "game-export__fields")(
                      div(cls := "field")(
                        label(cls := "field__label", `for` := "game-export-sfen")("SFEN"),
                        div(cls := "field__value")(
                          input(
                            id  := "game-export-sfen",
                            tpe := "text",
                            readonly,
                            spellcheck := false,
                            cls        := "autoselect analyse__underboard__sfen",
                          ),
                          copyButton("game-export-sfen"),
                        ),
                      ),
                      div(cls := "field field--multiline")(
                        label(cls := "field__label", `for` := "game-export-kif")(trans.kif()),
                        div(cls := "field__value")(
                          textarea(
                            id := "game-export-kif",
                            readonly,
                            spellcheck := false,
                            cls        := "autoselect",
                          )(kif),
                          copyButton("game-export-kif"),
                        ),
                      ),
                    ),
                    div(cls := "game-export__section")(
                      form(cls := "game-export__options")(
                        List(
                          ("clocks", trans.clock.txt(), pov.game.imported),
                          ("evals", trans.search.analysis.txt(), !pov.game.metadata.analysed),
                          ("shiftJis", "SHIFT-JIS", false),
                        ).map(v =>
                          label(
                            input(
                              id    := s"notation-option_${v._1}",
                              value := v._1,
                              tpe   := "checkbox",
                            )(v._3 option (st.disabled := true)),
                            v._2,
                          ),
                        ),
                      ),
                      div(cls := "game-export__actions")(
                        a(
                          dataIcon := Icons.download,
                          cls      := "text game-export__notation",
                          href     := s"${routes.Game.exportOne(game.id)}",
                        )(trans.kif()),
                        a(
                          dataIcon := Icons.download,
                          cls := s"text game-export__notation${!(pov.game.variant.standard) ?? " disabled"}",
                          href := s"${routes.Game.exportOne(game.id)}?csa=1",
                        )(trans.csa()),
                      ),
                    ),
                    div(cls := "game-export__section")(
                      div(cls := "game-export__actions")(
                        a(
                          dataIcon := Icons.share,
                          cls := s"text${!Game.gifVariants.contains(pov.game.variant) ?? " disabled"}",
                          target := "_blank",
                          href   := cdnUrl(routes.Export.gif(pov.gameId, pov.color.name).url),
                        )("GIF"),
                        button(
                          tpe      := "button",
                          dataIcon := Icons.screenFull,
                          cls      := "text embed-howto",
                          title    := trans.embedInYourWebsite.txt(),
                        )("HTML"),
                        (game.isKifImport || game.isCsaImport) option a(
                          dataIcon := Icons.download,
                          cls      := "text",
                          href := s"${routes.Game.exportOne(game.id)}?imported=1${game.isCsaImport ?? "&csa=1"}",
                        )(trans.downloadImported()),
                      ),
                    ),
                  ),
                ),
              ),
              div(cls := "analyse__acpl"),
              views.html.chat.members,
            ),
        ),
      ),
    )
  }
}
