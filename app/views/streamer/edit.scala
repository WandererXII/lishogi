package views.html.streamer

import controllers.routes
import play.api.data.Form

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.common.String.html.richText

object edit extends Context.ToLang {

  import trans.streamer._

  def apply(
      s: lila.streamer.Streamer.WithUserAndStream,
      form: Form[_],
      modData: Option[((List[lila.mod.Modlog], List[lila.user.Note]), List[lila.streamer.Streamer])],
  )(implicit ctx: Context) = {
    val granted = s.streamer.approval.granted
    val statusBox = (ctx.is(s.user) && s.streamer.listed.value) option div(
      cls      := s"status is${granted ?? "-green"}${s.streamer.completeEnough ?? " highlight"}",
      dataIcon := (if (granted) Icons.correct else Icons.infoCircle),
    )(
      if (granted)
        frag(
          approved(),
          s.streamer.approval.tier > 0 option frag(
            br,
            strong(youHaveBeenSelectedFrontpage()),
          ),
        )
      else
        frag(
          if (s.streamer.approval.requested) pendingReview()
          else
            frag(
              if (s.streamer.completeEnough)
                whenReady(
                  postForm(action := routes.Streamer.approvalRequest)(
                    button(
                      tpe := "submit",
                      cls := "button",
                    )(
                      requestReview(),
                    ),
                  ),
                )
              else pleaseFillIn(),
            ),
        ),
    )

    views.html.base.layout(
      title = s"${s.user.titleUsername} ${lishogiStreamer.txt()}",
      moreCss = cssTag("misc.streamer.form"),
      moreJs = jsTag("misc.streamer-form"),
      csp = defaultCsp
        .copy(
          connectSrc = env.imgDomain :: defaultCsp.connectSrc,
        )
        .some,
    ) {
      main(cls := "page-menu")(
        bits.menu("edit", s.withoutStream.some),
        div(cls := "page-menu__content box streamer-edit")(
          if (ctx.is(s.user)) frag(div(cls := "box__top")(h1(editPage())), bits.rules)
          else show.header(s),
          div(cls := "box__pad") {
            frag(
              statusBox,
              isGranted(_.Streamers) option approvalPanel(s.streamer),
              modData.map { case ((log, notes), same) =>
                div(cls := "mod_log")(
                  div(
                    strong(cls := "text", dataIcon := Icons.warning)(
                      "Moderation history",
                      log.isEmpty option ": nothing to show.",
                    ),
                    log.nonEmpty option ul(
                      log.map { e =>
                        li(
                          showUsernameById(e.mod.some),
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
                  div(
                    strong(cls := "text", dataIcon := Icons.warning)(
                      "Moderator notes",
                      notes.isEmpty option ": nothing to show.",
                    ),
                    notes.nonEmpty option ul(
                      notes.map { note =>
                        li(
                          p(cls := "meta")(
                            showUsernameById(note.from.some),
                            " ",
                            momentFromNow(note.date),
                          ),
                          p(cls := "text")(richText(note.text)),
                        )
                      },
                    ),
                  ),
                  div(
                    strong(cls := "text", dataIcon := Icons.warning)(
                      "Streamers with same Twitch or YouTube",
                      same.isEmpty option ": nothing to show.",
                    ),
                    same.nonEmpty option table(cls := "slist")(
                      same.map { s =>
                        tr(
                          td(showUsernameById(s.userId.some)),
                          td(s.name),
                          td(
                            s.twitch.map(t => a(href := s"https://twitch.tv/${t.userId}")(t.userId)),
                          ),
                          td(
                            s.youTube.map(t =>
                              a(href := s"https://youtube.com/channel/${t.channelId}")(t.channelId),
                            ),
                          ),
                          td(momentFromNow(s.createdAt)),
                        )
                      },
                    ),
                  ),
                )
              },
              postForm(
                cls    := "form3",
                action := s"${routes.Streamer.edit}${!ctx.is(s.user) ?? s"?u=${s.user.id}"}",
              )(
                form3.split(
                  form3.group(
                    form("twitch"),
                    twitchUsername(),
                    help = optionalOrEmpty().some,
                    half = true,
                  )(form3.input(_)),
                  form3.group(
                    form("youTube"),
                    youtubeChannelId(),
                    help = frag(
                      optionalOrEmpty(),
                      br,
                      a(
                        targetBlank,
                        href := "https://support.google.com/youtube/answer/3250431",
                      )("support.google.com"),
                    ).some,
                    half = true,
                  )(form3.input(_)),
                ),
                form3.group(form("picturePath"), trans.profilePicture()) { f =>
                  form3.imageUploader(
                    f,
                    lila.common.ImageStorage
                      .uploadSecret(~ctx.userId, env.imgUploadKey),
                  )
                },
                form3.split(
                  form3.group(
                    form("name"),
                    streamerName(),
                    help = keepItShort.pluralSame(25).some,
                    half = true,
                  )(form3.input(_)),
                  form3.checkbox(
                    form("listed"),
                    visibility(),
                    help = whenApproved().some,
                    half = true,
                  ),
                ),
                form3.group(
                  form("headline"),
                  headline(),
                  help = tellUsAboutTheStream().some,
                )(form3.input(_)),
                form3.group(form("description"), longDescription())(form3.textarea(_)(rows := 10)),
                form3.actions(
                  a(href := routes.Streamer.show(s.user.username))(trans.cancel()),
                  form3.submit(trans.save()),
                ),
              ),
            )
          },
        ),
      )
    }
  }

  private def approvalPanel(streamer: lila.streamer.Streamer)(implicit ctx: Context) = {
    import lila.streamer.Streamer.Decision
    val approval = streamer.approval
    def decide(decision: Decision, klass: String, icon: Option[String] = None) =
      submitButton(
        name     := "decision",
        value    := decision.key,
        cls      := List("button" -> true, klass -> true, "text" -> icon.isDefined),
        dataIcon := icon,
      )
    div(cls := "streamer-approval")(
      div(cls := "streamer-approval__status")(
        strong(
          if (approval.granted) "Approved"
          else if (approval.ignored) "Requests are ignored"
          else if (approval.requested) "Waiting for approval"
          else "Not approved, no active request",
        ),
        approval.granted option approval.lastGrantedAt.map(momentFromNow(_)),
      ),
      postForm(
        cls    := "streamer-approval__decision",
        action := routes.Streamer.decide(streamer.userId),
      )(
        if (approval.granted)
          decide(Decision.Decline, "button-red button-empty confirm", Icons.cancel.some)(
            title := "Remove this streamer from the streamers list",
          )("Remove approval")
        else
          frag(
            decide(Decision.Approve, "button-green", Icons.correct.some)("Approve"),
            approval.inQueue option
              decide(Decision.Decline, "button-red", Icons.cancel.some)("Decline"),
            if (approval.ignored)
              decide(Decision.Unignore, "button-empty streamer-approval__ignore")("Stop ignoring")
            else
              decide(Decision.Ignore, "button-empty streamer-approval__ignore confirm")(
                title := "Decline and ignore all further requests from this streamer",
              )("Ignore"),
          ),
      ),
      approval.granted option postForm(
        cls    := "streamer-approval__tier",
        action := routes.Streamer.setTier(streamer.userId),
      )(
        label(`for` := "streamer-tier")("Homepage tier"),
        st.select(id := "streamer-tier", name := "tier")(
          lila.streamer.Streamer.tierChoices.map { case (tier, label) =>
            option(value := tier.toString, (tier == approval.tier) option selected)(label)
          },
        ),
        submitButton(cls := "button button-empty")(trans.save()),
        p(cls := "form-help")(
          "Higher tier has more chance to hit homepage. Zero is never featured.",
        ),
      ),
    )
  }

  def create(implicit ctx: Context) =
    views.html.base.layout(
      title = becomeStreamer.txt(),
      moreCss = cssTag("misc.streamer.form").some,
    )(
      main(cls := "page-menu")(
        bits.menu("create", none),
        div(cls := "page-menu__content box streamer-edit")(
          div(cls := "box__top")(h1(doYouHaveStream())),
          bits.rules,
          postForm(cls := "streamer-new", action := routes.Streamer.create)(
            submitButton(cls := "button button-fat text", dataIcon := Icons.mic)(hereWeGo()),
          ),
        ),
      ),
    )
}
