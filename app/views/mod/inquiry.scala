package views.html.mod

import scala.util.matching.Regex

import controllers.routes

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.common.String.html.richText

object inquiry {

  // simul game study tournament
  private val commFlagRegex = """\[FLAG\] (\w+)/(\w{8})(?:/w)? (.+)(?:\n|$)""".r

  def renderAtomText(atom: lila.report.Report.Atom) =
    richText(
      commFlagRegex.replaceAllIn(
        atom.simplifiedText,
        m => {
          val id = m.group(2)
          val path = m.group(1) match {
            case "game"       => routes.Round.gameOrChallengeDefault(id)
            case "tournament" => routes.Tournament.show(id)
            case _            => s"/${m.group(1)}/$id"
          }
          Regex.quoteReplacement(s"$netBaseUrl$path ${m.group(3)}")
        },
      ),
    )

  def apply(in: lila.mod.Inquiry)(implicit ctx: Context) = {
    def renderReport(r: lila.report.Report) =
      div(cls := "doc report")(
        r.bestAtoms(10).map { atom =>
          div(cls := "atom")(
            h3(
              reportScore(atom.score),
              showUsernameById(atom.by.value.some, withOnline = false),
              " for ",
              strong(r.reason.name),
              " ",
              momentFromNow(atom.at),
            ),
            p(renderAtomText(atom)),
          )
        },
      )

    def renderNote(r: lila.user.Note) =
      div(cls := "doc note")(
        h3("by ", showUsernameById(r.from.some, withOnline = false), ", ", momentFromNow(r.date)),
        p(richText(r.text)),
      )

    def autoNextInput = input(cls := "auto-next", tpe := "hidden", name := "next", value := "1")

    def markButton(active: Boolean) =
      submitButton(
        cls := List(
          "fbt icon" -> true,
          "active"   -> active,
        ),
      )

    div(id := "inquiry")(
      i(title := "Costello the Inquiry Octopus", cls := "costello"),
      div(cls := "meat")(
        showUsername(in.user, withModLink = true),
        div(cls := "docs reports")(
          div(cls := "expendable")(
            in.allReports.map(renderReport),
          ),
        ),
        isGranted(_.ModLog) option div(
          cls := List(
            "dropper counter history" -> true,
            "empty"                   -> in.history.isEmpty,
          ),
        )(
          span(
            countTag(in.history.size),
            "Mod log",
          ),
          in.history.nonEmpty option div(
            ul(
              in.history.map { e =>
                li(
                  showUsernameById(e.mod.some, withOnline = false),
                  " ",
                  b(e.showAction),
                  " ",
                  e.details,
                  " ",
                  momentFromNow(e.date),
                )
              },
            ),
          ),
        ),
        div(
          cls := List(
            "dropper counter notes" -> true,
            "empty"                 -> in.notes.isEmpty,
          ),
        )(
          span(
            countTag(in.notes.size),
            "Notes",
          ),
          (isGranted(_.ModNote) || in.notes.nonEmpty) option div(
            isGranted(_.ModNote) option postForm(
              cls    := "note",
              action := s"${routes.User.writeNote(in.user.username)}?note",
            )(
              textarea(
                name        := "text",
                placeholder := "Write a mod note",
                required,
                minlength := 3,
              ),
              input(tpe := "hidden", name := "mod", value := "true"),
              div(cls := "submission")(
                submitButton(cls := "button thin")("SEND"),
              ),
            ),
            in.notes.map(renderNote),
          ),
        ),
      ),
      div(cls := "links")(
        in.report.boostWith
          .map { userId =>
            a(href := s"${routes.User.games(in.user.id, "search")}?players.b=${userId}")(
              "View",
              br,
              "Games",
            )
          }
          .getOrElse {
            in.report.bestAtomByHuman.map { atom =>
              a(href := s"${routes.User.games(in.user.id, "search")}?players.b=${atom.by.value}")(
                "View",
                br,
                "Games",
              )
            }
          },
        isGranted(_.Shadowban) option
          a(href := routes.Mod.communicationPublic(in.user.id))("View", br, "Comms"),
      ),
      div(cls := "actions")(
        isGranted(_.ModMessage) option div(cls := "dropper warn buttons")(
          iconTag(Icons.mail),
          div(
            lila.msg.MsgPreset.all.map { preset =>
              postForm(action := routes.Mod.warn(in.user.username, preset.name))(
                submitButton(cls := "fbt")(preset.name),
                autoNextInput,
              )
            },
          ),
        ),
        isGranted(_.MarkEngine) option {
          val url = routes.Mod.engine(in.user.username, !in.user.marks.engine).url
          div(cls := "dropper engine buttons")(
            postForm(action := url, cls := "main", title := "Mark as cheat")(
              markButton(in.user.marks.engine)(dataIcon := Icons.cogs),
              autoNextInput,
            ),
            thenForms(url, markButton(false)),
          )
        },
        isGranted(_.MarkBooster) option {
          val url = routes.Mod.booster(in.user.username, !in.user.marks.boost).url
          div(cls := "dropper booster buttons")(
            postForm(action := url, cls := "main", title := "Mark as booster or sandbagger")(
              markButton(in.user.marks.boost)(dataIcon := Icons.chartLine),
              autoNextInput,
            ),
            thenForms(url, markButton(false)),
          )
        },
        isGranted(_.Shadowban) option {
          val url = routes.Mod.troll(in.user.username, !in.user.marks.troll).url
          div(cls := "dropper shadowban buttons")(
            postForm(
              action := url,
              title  := (if (in.user.marks.troll) "Un-shadowban" else "Shadowban"),
              cls    := "main",
            )(
              markButton(in.user.marks.troll)(dataIcon := Icons.talk),
              autoNextInput,
            ),
            thenForms(url, markButton(false)),
          )
        },
        isGranted(_.CloseAccount) option {
          val url = routes.Mod.alt(in.user.username, !in.user.marks.alt).url
          div(cls := "dropper alt buttons")(
            postForm(action := url, cls := "main", title := "Close alt account")(
              markButton(in.user.marks.alt)(i("A")),
              autoNextInput,
            ),
            thenForms(url, markButton(false)),
          )
        },
        div(cls := "dropper more buttons")(
          iconTag(Icons.expand),
          div(
            postForm(action := routes.Report.xfiles(in.report.id))(
              submitButton(
                cls := List("fbt" -> true, "active" -> (in.report.room.key == "xfiles")),
              )(
                "Move to X-Files",
              ),
              autoNextInput,
            ),
          ),
        ),
      ),
      div(cls := "actions close")(
        span(cls := "switcher", title := "Automatically open next report")(
          span(cls := "switch")(
            form3.cmnToggle("auto-next", "auto-next", checked = true),
          ),
        ),
        postForm(
          action := routes.Report.process(in.report.id),
          title  := "Dismiss this report as processed.",
          cls    := "process",
        )(
          submitButton(dataIcon := Icons.thumbsUp, cls := "fbt"),
          autoNextInput,
        ),
        postForm(
          action := routes.Report.inquiry(in.report.id),
          title  := "Cancel the inquiry, re-instore the report",
          cls    := "cancel",
        )(
          submitButton(dataIcon := Icons.cancel, cls := "fbt"),
        ),
      ),
    )
  }

  private def thenInput(what: String) = input(tpe := "hidden", name := "then", value := what)
  private def thenForms(url: String, button: Tag) =
    div(
      postForm(
        action := url,
        button("And stay on this report"),
        thenInput("back"),
      ),
      postForm(
        action := url,
        button("Then open profile"),
        thenInput("profile"),
      ),
    )
}
