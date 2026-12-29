package views.html
package coach

import controllers.routes

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.common.String.html.richText

object show {

  import trans.coach._

  private def section(title: Frag, text: Option[lila.coach.CoachProfile.RichText]) =
    text.map { t =>
      st.section(
        h2(title),
        div(cls := "content")(richText(t.value)),
      )
    }

  def apply(
      c: lila.coach.Coach.WithUser,
      studies: Seq[lila.study.Study.WithChaptersAndLiked],
  )(implicit ctx: Context) = {
    val profile   = c.coach.profile
    val coachName = s"${c.user.title.??(t => s"$t ")}${c.user.realNameOrUsername}"
    val title     = xCoachesStudents.txt(coachName)
    views.html.base.layout(
      title = title,
      moreCss = cssTag("misc.coach"),
      openGraph = lila.app.ui
        .OpenGraph(
          title = title,
          url = s"$netBaseUrl${routes.Coach.show(c.user.username)}",
          `type` = "profile",
          description = shorten(~(c.coach.profile.headline), 152),
          image = c.coach.picturePath.map(p =>
            urlOrImageStorageUrl(
              p.value,
              lila.common.ImageStorage.Imgproxy
                .opts(
                  width = 600,
                  height = 600,
                )
                .some,
            ),
          ),
        )
        .some,
    ) {
      val isMe = ctx.me.exists(c.coach.is)
      val sections = List(
        section(aboutMe(), profile.description),
        section(playingExperience(), profile.playingExperience),
        section(teachingExperience(), profile.teachingExperience),
        section(otherExperiences(), profile.otherExperience),
        section(bestSkills(), profile.skills),
        section(teachingMethod(), profile.methodology),
      ).flatten
      main(cls := "page-menu")(
        st.nav(cls := "page-menu__menu subnav")(
          a(href := routes.Coach.all())(trans.coaches()),
          a(cls := "active", href := routes.Coach.show(c.user.username))(widget.titleName(c)),
          isMe option a(href := routes.Coach.edit)(editMyCoachProfile()),
          div(cls := "sep"),
          a(href := routes.User.show(c.user.username))(viewXProfile(c.user.username)),
        ),
        div(cls := "page-menu__content box coach-show")(
          isMe option p(cls := s"coach-show__status${c.coach.isListed ?? " public"}")(
            if (c.coach.isListed) thisPageIsNowPublic() else thisPageIsNotPublicYet(),
          ),
          div(cls := "coach-widget")(
            widget(
              c,
              link = false,
              action = (!isMe && ctx.noKid) option a(
                cls      := "coach-message button text",
                dataIcon := Icons.talk,
                href     := s"${routes.Msg.convo(c.user.username)}",
              )(sendPM()),
            ),
          ),
          sections.nonEmpty option div(cls := "coach-show__sections")(sections),
          studies.nonEmpty option st.section(cls := "coach-show__studies")(
            h2(publicStudies()),
            div(cls := "studies")(
              studies.map { s =>
                st.article(cls := "study")(study.bits.widget(s, h3))
              },
            ),
          ),
          profile.youtubeUrls.nonEmpty option st.section(cls := "coach-show__youtube")(
            h2(
              profile.youtubeChannelUrl.map { url =>
                a(href := url, target := "_blank", rel := "nofollow noopener")(youtubeVideos())
              } getOrElse youtubeVideos(),
            ),
            div(cls := "list")(
              profile.youtubeUrls.map { url =>
                iframe(
                  src                 := url.value,
                  attr("frameborder") := "0",
                  frame.allowfullscreen,
                )
              },
            ),
          ),
        ),
      )
    }
  }
}
