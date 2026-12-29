package views.html.mod

import controllers.routes

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.common.String.html.richText
import lila.hub.actorApi.shutup.PublicSource

object communication {

  def apply(
      u: lila.user.User,
      players: List[(lila.game.Pov, lila.chat.Chat)],
      convos: List[lila.msg.MsgConvo],
      publicLines: List[lila.shutup.PublicLine],
      notes: List[lila.user.Note],
      history: List[lila.mod.Modlog],
      priv: Boolean,
  )(implicit ctx: Context) =
    views.html.base.layout(
      title = u.username + " communications",
      moreCss = frag(
        cssTag("user.mod.communication"),
        isGranted(_.UserSpy) option cssTag("user.mod.user"),
      ),
      moreJs = frag(
        isGranted(_.UserSpy) option jsTag("user.mod"),
      ),
    ) {
      main(id := "communication", cls := "box box-pad")(
        h1(
          div(cls := "title")(showUsername(u), " communications"),
          div(cls := "actions")(
            a(
              cls      := "button button-empty mod-zone-toggle",
              href     := routes.User.mod(u.username),
              dataIcon := Icons.agent,
            ),
            isGranted(_.ViewPrivateComms) option {
              if (priv)
                a(cls := "priv button active", href := routes.Mod.communicationPublic(u.username))(
                  "PMs",
                )
              else
                a(
                  cls   := "priv button",
                  href  := routes.Mod.communicationPrivate(u.username),
                  title := "View private messages. This will be logged in the mod log",
                )("PMs")
            },
          ),
        ),
        isGranted(_.UserSpy) option div(cls := "mod-zone none"),
        history.nonEmpty option frag(
          h2("Moderation history"),
          div(cls := "history")(
            history.map { e =>
              div(
                showUsernameById(e.mod.some),
                " ",
                b(e.showAction),
                " ",
                u.username,
                " ",
                e.details,
                " ",
                momentFromNowOnce(e.date),
              )
            },
          ),
        ),
        notes.nonEmpty option frag(
          h2("Notes from other users"),
          div(cls := "notes")(
            notes.map { note =>
              div(
                showUsernameById(note.from.some),
                " ",
                momentFromNowOnce(note.date),
                ": ",
                richText(note.text),
              )
            },
          ),
        ),
        h2("Dubious public chats"),
        if (publicLines.isEmpty) strong("None!")
        else
          ul(cls := "public_chats")(
            publicLines.reverse.map { line =>
              li(
                div(cls := "source")(line.from.map(publicSource)),
                div(cls := "message")(div(cls := "text-body")(line.text)),
                div(cls := "date")(line.date.fold[Frag]("[OLD]")(momentFromNowOnce)),
              )
            },
          ),
        priv option frag(
          h2("Recent game chats"),
          div(cls := "player_chats")(
            players.map { case (pov, chat) =>
              div(cls := "game")(
                a(
                  href := routes.Round.gameOrChallenge(pov.gameId, pov.color.name),
                  cls := List(
                    "title"        -> true,
                    "friend_title" -> pov.game.fromFriend,
                  ),
                  title := pov.game.fromFriend.option("Friend game"),
                )(
                  span(cls := "name")(pov.opponent.userId.fold(anonSpan)(usernameOrId)),
                  momentFromNowOnce(pov.game.movedAt),
                ),
                div(cls := "chat")(
                  chat.lines.map { line =>
                    div(
                      cls := List(
                        "line"    -> true,
                        "author"  -> (line.author.toLowerCase == u.id),
                        "system"  -> line.isSystem,
                        "deleted" -> line.deleted,
                      ),
                    )(
                      showUsernameById(
                        line.author.toLowerCase.some,
                        withOnline = false,
                      ),
                      nbsp,
                      if (line.isSystem) lila.chat.SystemLineText(line.text)
                      else span(cls := "text-body")(richText(line.text)),
                    )
                  },
                ),
              )
            },
          ),
          div(cls := "threads")(
            h2("Recent inbox messages"),
            convos.map { convo =>
              div(cls := "thread")(
                div(cls := "title")(showUsernameLight(convo.contact)),
                div(cls := "posts")(
                  convo.msgs.reverse.map { msg =>
                    val author = msg.user == u.id
                    div(cls := List("post" -> true, "author" -> author))(
                      strong(if (author) u.username else convo.contact.name),
                      div(cls := "message")(div(cls := "text-body")(richText(msg.text))),
                      momentFromNowOnce(msg.date),
                    )
                  },
                ),
              )
            },
          ),
        ),
      )
    }

  private def publicSource(source: PublicSource)(implicit ctx: Context): Frag = {
    val (icon, link) = source match {
      case PublicSource.Tournament(id) =>
        Icons.trophy -> a(href := routes.Tournament.show(id))(tournamentIdToName(id))
      case PublicSource.Simul(id) => Icons.simul  -> views.html.simul.bits.link(id)
      case PublicSource.Team(id)  => Icons.people -> views.html.team.bits.link(id)
      case PublicSource.Game(id) =>
        Icons.challenge -> a(href := routes.Round.gameOrChallengeDefault(id))("Game #", id)
      case PublicSource.Study(id) =>
        Icons.study -> a(href := routes.Study.show(id))("Study #", id)
      case PublicSource.Chatroom(id)    => Icons.talk -> frag("Chatroom: ", id)
      case PublicSource.Unknown(source) => Icons.talk -> frag("Unknown: ", source)
    }
    span(cls := "text", dataIcon := icon)(link)
  }
}
