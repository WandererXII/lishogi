package views.html

import controllers.routes
import play.api.data.Form
import play.api.i18n.Lang

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.appeal.Appeal
import lila.common.String.html.richText
import lila.report.Report.Inquiry
import lila.report.Suspect
import lila.user.User

object appeal2 {

  def home(appeal: Option[Appeal], textForm: Form[_])(implicit ctx: Context) =
    layout(trans.contact.appeal.txt()) {
      main(cls := "page-small box box-pad page appeal")(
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

  def show(appeal: Appeal, suspect: Suspect, inquiry: Option[Inquiry], textForm: Form[_])(implicit
      ctx: Context,
  ) =
    layout(s"Appeal by ${suspect.user.username}") {
      main(cls := "page-small box box-pad page appeal")(
        renderAppeal(
          appeal,
          textForm,
          asMod = true,
          inquiry = inquiry.map(_.mod).exists(ctx.userId.has),
        ),
        div(cls := "appeal__actions")(
          inquiry match {
            case None =>
              postForm(action := routes.Mod.spontaneousInquiry(appeal.id))(
                submitButton(cls := "button")("Handle this appeal"),
              )
            case Some(Inquiry(mod, _)) if ctx.userId has mod =>
              frag(
                postForm(action := routes.Report.inquiry(appeal.id))(
                  submitButton(cls := "button")("Release this appeal"),
                ),
                if (appeal.isOpen)
                  frag(
                    postForm(action := routes.Appeal.act(suspect.user.username, "close"))(
                      submitButton("Close")(cls := "button button-red"),
                    ),
                    if (appeal.isMuted)
                      postForm(action := routes.Appeal.act(suspect.user.username, "open"))(
                        submitButton("Un-mute")(cls := "button button-green"),
                      )
                    else
                      postForm(action := routes.Appeal.act(suspect.user.username, "mute"))(
                        submitButton("Mute")(cls := "button button-red"),
                      ),
                  )
                else
                  postForm(action := routes.Appeal.act(suspect.user.username, "open"))(
                    submitButton("Open")(cls := "button button-green"),
                  ),
              )
            case Some(Inquiry(mod, _)) => frag(showUsernameById(mod.some), " is handling this.")
          },
        ),
      )
    }

  def queue(
      appeals: List[Appeal],
      inquiries: Map[User.ID, Inquiry],
      counts: lila.report.Room.Counts,
      streamers: Int,
      nbAppeals: Int,
      puzzles: Int,
  )(implicit ctx: Context) =
    views.html.report.list.layout("appeal", counts, streamers, nbAppeals, puzzles)(
      table(cls := "slist slist-pad see")(
        thead(
          tr(
            th("By"),
            th("Last message"),
            th,
          ),
        ),
        tbody(
          appeals.map { appeal =>
            tr(cls := List("new" -> appeal.isOpen))(
              td(
                showUsernameById(appeal.id.some),
              ),
              td(appeal.msgs.lastOption map { msg =>
                shorten(msg.text, 140)
              }),
              td(
                a(href := routes.Appeal.show(appeal.id), cls := "button")("View"),
                inquiries.get(appeal.id) map { i =>
                  frag(showUsernameById(i.mod.some), " is handling this")
                },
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
      inquiry: Boolean = false,
  )(implicit
      ctx: Context,
  ) =
    frag(
      h1(
        if (asMod)
          frag(
            if (appeal.isOpen) "Ongoing appeal" else "Closed appeal",
            " : ",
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
        (asMod == inquiry) && (appeal.isOpen || !asMod) option renderForm(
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
      form3.submit(trans.send()),
    )
}
