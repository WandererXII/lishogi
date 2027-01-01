package views.html.simul

import controllers.routes
import play.api.libs.json.Json
import views.html.base.bits.metaRow
import views.html.base.bits.sfenAnalysisLink

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._

object show {

  private val whenCls = "simul__when"

  def apply(
      sim: lila.simul.Simul,
      socketVersion: lila.socket.Socket.SocketVersion,
      data: play.api.libs.json.JsObject,
      chatOption: Option[lila.chat.Chat.Mine],
      stream: Option[lila.streamer.Stream],
      team: Option[lila.team.Team],
  )(implicit ctx: Context) =
    views.html.base.layout(
      moreCss = cssTag("simul.show"),
      title = trans.xSimul.txt(sim.name),
      moreJs = frag(
        moduleJsTag(
          "simul",
          Json.obj(
            "data"          -> data,
            "socketVersion" -> socketVersion.value,
            "userId"        -> ctx.userId,
            "chat" -> chatOption.map { c =>
              views.html.chat.json(
                c.chat,
                name = trans.chatRoom.txt(),
                timeout = c.timeout,
                resourceId = lila.chat.Chat.ResourceId(s"simul/${c.chat.id}"),
                localMod = ctx.userId has sim.hostId,
              )
            },
          ),
        ),
      ),
    ) {
      val variantOpt    = sim.variants.headOption.ifTrue(sim.variants.size == 1)
      val variantForced = variantOpt.getOrElse(shogi.variant.Standard)
      val handicapOpt = (for {
        variant <- variantOpt
        sfen    <- sim.position
        handicap <- shogi.Handicap.allByVariant
          .get(variant)
          .flatMap(hs => hs.find(_.sfen.truncate == sfen.truncate))
      } yield (handicap))
      main(cls := "simul")(
        st.aside(cls := "simul__side")(
          div(cls := "side-meta simul__meta")(
            div(cls := "side-meta__head")(
              iconTag(Icons.simul),
              div(cls := "side-meta__setup")(
                p(cls := "setup")(
                  sim.clock.config.show,
                  " · ",
                  sim.variants.map(v => variantName(v)).mkString(", "),
                ),
                p(
                  trans.casual(),
                  " · ",
                  trans.hostColorX(sim.hostColor match {
                    case Some(hostColor) => {
                      if (handicapOpt.isDefined) handicapColorName(hostColor)
                      else standardColorName(hostColor)
                    }
                    case _ => trans.randomColor()
                  }),
                ),
              ),
              ((isGranted(_.ManageSimul) || ctx.userId.has(sim.hostId)) && sim.isCreated) option a(
                cls      := "side-meta__edit",
                href     := routes.Simul.edit(sim.id),
                title    := trans.edit.txt(),
                dataIcon := Icons.gear,
              ),
            ),
            dl(cls := "side-meta__info")(
              metaRow(trans.host(), showUsernameById(sim.hostId.some)),
              // ui/simul updates this row when the simul starts or ends
              (sim.finishedAt
                .map { d => metaRow(trans.finished(), absClientDateTime(d), whenCls) })
                .orElse(sim.startedAt.map { d =>
                  metaRow(trans.simulStartedAt(), momentFromNow(d), whenCls)
                })
                .orElse(sim.estimatedStartAt.map { d =>
                  metaRow(trans.estimatedStart(), absClientDateTime(d), whenCls)
                }),
              (sim.clock.hostExtraMinutes > 0) option metaRow(
                trans.simulHostExtraTime(),
                trans.nbMinutes.pluralSameTxt(sim.clock.hostExtraMinutes),
              ),
              handicapOpt map { h =>
                metaRow(
                  trans.handicap(),
                  frag(
                    strong(h.japanese),
                    s" ${h.english} · ",
                    sfenAnalysisLink(variantForced, h.sfen),
                  ),
                )
              } orElse sim.position.map { sfen =>
                metaRow(
                  trans.fromPosition(),
                  sfenAnalysisLink(variantForced, sfen),
                )
              },
            ),
            (~sim.proMode || team.isDefined) option st.section(
              ~sim.proMode option p(cls := "text", dataIcon := Icons.crown)(trans.proMode()),
              team map { t =>
                p(trans.mustBeInTeam(a(href := routes.Team.show(t.id))(t.name)))
              },
            ),
          ),
          stream.map { s =>
            views.html.streamer.bits.contextualWrap(s.streamer.userId)
          },
          chatOption.isDefined option views.html.chat.frag,
        ),
        div(cls := "simul__main box")(spinner),
      )
    }
}
