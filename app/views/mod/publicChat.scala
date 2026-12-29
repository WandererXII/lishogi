package views.html.mod

import controllers.routes
import play.api.mvc.Call

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.common.String.html.richText

object publicChat {

  def apply(
      tourChats: List[(lila.tournament.Tournament, lila.chat.Chat)],
      simulChats: List[(lila.simul.Simul, lila.chat.Chat)],
  )(implicit ctx: Context) =
    views.html.base.layout(
      title = "Public Chats",
      moreCss = cssTag("user.mod.communication"),
      moreJs = jsTag("user.public-chat"),
    ) {
      main(cls := "page-menu")(
        views.html.mod.menu("public-chat"),
        div(id := "comm-wrap")(
          div(id := "communication", cls := "page-menu__content public_chat box box-pad")(
            h2("Tournament Chats"),
            renderChats(tourChats.map { case (tour, chat) =>
              (routes.Tournament.show(tour.id), frag(tour.name), chat)
            }),
            h2("Simul Chats"),
            renderChats(simulChats.map { case (simul, chat) =>
              (routes.Simul.show(simul.id), trans.xSimul(simul.name), chat)
            }),
          ),
        ),
      )
    }

  private def renderChats(chats: List[(Call, Frag, lila.chat.Chat)])(implicit ctx: Context): Frag =
    if (chats.isEmpty) strong("None!")
    else
      div(cls := "player_chats")(
        chats.map { case (url, name, chat) =>
          div(cls := "game")(
            a(cls := "title", href := url)(span(cls := "name")(name)),
            div(cls := "chat")(
              chat.lines.filter(_.isVisible).map { line =>
                div(cls := List("line" -> true, "system" -> line.isSystem))(
                  showUsernameById(line.author.toLowerCase.some, withOnline = false),
                  nbsp,
                  if (line.isSystem) frag(line.text)
                  else span(cls := "text-body")(richText(line.text)),
                )
              },
            ),
          )
        },
      )
}
