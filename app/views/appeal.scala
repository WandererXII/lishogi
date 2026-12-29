package views.html

import controllers.routes
import play.api.data.Form
import play.api.i18n.Lang

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.appeal.Appeal
import lila.common.String.html.richText
import lila.report.Suspect
import lila.user.User

object appeal2 {

  def home(appeal: Option[Appeal], textForm: Form[_])(implicit ctx: Context) =
    layout(trans.contact.appeal.txt()) {
      main(cls := "box box-pad page appeal")(
        appeal match {
          case Some(ap) => renderAppeal(ap, textForm, asMod = false)
          case None     => newAppeal(textForm)
        },
      )
    }

  def newAppeal(textForm: Form[_])(implicit ctx: Context) =
    frag(
      h1(trans.contact.appealModerationDecision()),
      renderHelp,
      div(cls := "body")(
        renderForm(textForm, action = routes.Appeal.post.url, isNew = true),
      ),
    )

  def show(appeal: Appeal, suspect: Suspect, textForm: Form[_])(implicit ctx: Context) =
    layout(s"Appeal by ${suspect.user.username}") {
      main(cls := "box box-pad page appeal")(
        renderAppeal(appeal, textForm, asMod = true),
        div(cls := "appeal__actions")(
          if (appeal.isOpen)
            frag(
              actionForm(
                appeal,
                "close",
                "Close",
                "button-red",
                "The case is settled. If the user writes again, the appeal reopens as unread.",
              ),
              if (appeal.isMuted)
                actionForm(
                  appeal,
                  "open",
                  "Un-mute",
                  "button-green",
                  "New messages from the user mark the appeal as unread again.",
                )
              else
                actionForm(
                  appeal,
                  "mute",
                  "Mute",
                  "button-red button-empty",
                  "The user can keep writing, but new messages don't mark the appeal as unread.",
                ),
            )
          else
            actionForm(
              appeal,
              "open",
              "Open",
              "button-green",
              "Continue the appeal. It also reopens if the user writes again.",
            ),
          isGranted(_.UserSpy) option a(
            href     := s"${routes.User.show(suspect.user.username)}?mod",
            cls      := "button button-empty text",
            dataIcon := Icons.agent,
          )("Mod zone"),
        ),
      )
    }

  private def actionForm(
      appeal: Appeal,
      act: String,
      name: String,
      buttonCls: String,
      help: String,
  ) =
    postForm(cls := "appeal__action", action := routes.Appeal.act(appeal.id, act))(
      submitButton(cls := s"button $buttonCls")(name),
      p(help),
    )

  def queue(
      appeals: List[Appeal],
      counts: lila.report.Room.Counts,
      streamers: Int,
      nbAppeals: Int,
      puzzles: Int,
  )(implicit ctx: Context) =
    views.html.report.list.layout(
      "appeal",
      counts,
      streamers,
      nbAppeals,
      puzzles,
      moreJs = jsTag("user.appeal"),
    )(
      table(cls := "slist slist-pad see appeals")(
        thead(
          tr(
            th("By"),
            th("Last message"),
            th("Status"),
            th,
          ),
        ),
        tbody(
          appeals.map { appeal =>
            tr(cls := List("new" -> appeal.isUnread))(
              td(
                showUsernameById(appeal.id.some),
              ),
              td(appeal.msgs.lastOption map { msg =>
                div(cls := "appeal__msg__text")(shorten(msg.text, 140))
              }),
              td(cls := "status")(
                appeal.status.toString,
                br,
                momentFromNowOnce(appeal.updatedAt),
              ),
              td(
                a(
                  href := routes.Appeal.show(appeal.id),
                  cls  := List("button" -> true, "button-empty" -> !appeal.isUnread),
                )("View"),
              ),
            )
          },
        ),
      ),
    )

  private def layout(title: String)(body: Frag)(implicit ctx: Context) =
    views.html.base.layout(
      moreCss = frag(
        cssTag("misc.form3"),
        cssTag("user.appeal"),
      ),
      moreJs = frag(
        jsTag("user.appeal"),
      ),
      title = title,
    )(body)

  private def renderAppeal(
      appeal: Appeal,
      textForm: Form[_],
      asMod: Boolean,
  )(implicit ctx: Context) =
    frag(
      h1(
        if (asMod)
          frag(
            if (appeal.isMuted) "Muted appeal"
            else if (appeal.isOpen) "Ongoing appeal"
            else "Closed appeal",
            ": ",
            showUsernameById(appeal.id.some),
          )
        else if (appeal.isOpen) trans.contact.ongoingAppeal()
        else trans.contact.closedAppeal(),
      ),
      !asMod option renderHelp,
      div(cls := "body")(
        !asMod option renderStatus(appeal),
        appeal.msgs.map { msg =>
          div(cls := s"appeal__msg appeal__msg--${if (appeal isByMod msg) "mod" else "suspect"}")(
            div(cls := "appeal__msg__header")(
              renderUser(appeal, msg.by),
              momentFromNowOnce(msg.at),
            ),
            div(cls := "appeal__msg__text")(richText(msg.text)),
          )
        },
        (appeal.isOpen || !asMod) option renderForm(
          textForm,
          action =
            if (asMod) routes.Appeal.reply(appeal.id).url
            else routes.Appeal.post.url,
          isNew = false,
          asMod = asMod,
        ),
      ),
    )

  private def renderStatus(appeal: Appeal)(implicit lang: Lang) =
    div(cls := "appeal__status")(
      appeal.status match {
        case Appeal.Status.Closed => trans.contact.appealClosed()
        case Appeal.Status.Unread => trans.contact.appealBeingReviewed()
        case Appeal.Status.Read   => trans.contact.appealAwaitingInput()
        case Appeal.Status.Muted  => trans.contact.appealOnHold()
      },
    )

  private def renderHelp(implicit lang: Lang) = {
    def rules(text: Frag) = a(href := routes.Article.tos)(text)
    div(cls := "appeal__help")(
      p(
        trans.contact.appealIfRestricted(
          rules(trans.contact.appealLishogiRules()),
          rules(trans.contact.appealSaidRules()),
        ),
      ),
      p(trans.contact.appealIfYouBrokeRules(rules(trans.contact.appealLishogiRules()))),
      p(trans.contact.appealLyingConsequences(strong(trans.contact.appealDoNotLie()))),
    )
  }

  private def renderUser(appeal: Appeal, userId: User.ID)(implicit lang: Lang) =
    showUsernameById((if (appeal isAbout userId) userId else User.lishogiId).some)

  private def renderForm(form: Form[_], action: String, isNew: Boolean, asMod: Boolean = false)(
      implicit ctx: Context,
  ) =
    postForm(st.action := action)(
      form3.globalError(form),
      form3.group(
        form("text"),
        if (isNew) trans.contact.createAppeal()
        else if (asMod) frag("Add something to the appeal")
        else trans.contact.addToAppeal(),
      )(
        form3.textarea(_)(rows := 6, maxlength := Appeal.maxMsgLength),
      ),
      form3.action(form3.submit(trans.send())),
    )
}
