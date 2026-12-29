package views.html
package coach

import controllers.routes
import play.api.i18n.Lang

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.i18n.LangList

object widget {

  import trans.coach._

  def titleName(c: lila.coach.Coach.WithUser) =
    frag(
      c.user.title.map { t =>
        s"$t "
      },
      c.user.realNameOrUsername,
    )

  def pic(c: lila.coach.Coach.WithUser)(implicit lang: Lang) =
    c.coach.picturePath
      .map { path =>
        img(
          cls             := "picture",
          attr("loading") := "lazy",
          src := urlOrImageStorageUrl(
            path.value,
            lila.common.ImageStorage.Imgproxy
              .opts(
                width = 600,
                height = 600,
              )
              .some,
          ),
          alt := s"${c.user.titleUsername} - ${lishogiCoach.txt()}",
        )
      }
      .getOrElse {
        img(
          cls := "default picture",
          src := staticUrl("images/placeholder.png"),
          alt := defaultCoachPicture.txt(),
        )
      }

  def apply(c: lila.coach.Coach.WithUser, link: Boolean, action: Option[Frag] = None)(implicit
      ctx: Context,
  ) = {
    val profile  = c.user.profileOrDefault
    val location = profile.nonEmptyLocation
    val country  = profile.countryInfo
    val perfs    = c.user.best8Perfs.take(6).filter(c.user.hasEstablishedRating)
    frag(
      link option a(cls := "overlay", href := routes.Coach.show(c.user.username)),
      pic(c),
      div(cls := "overview")(
        (if (link) h2 else h1) (cls := "coach-name")(titleName(c)),
        c.coach.profile.headline.map { p(cls := "headline")(_) },
        table(
          tbody(
            (location.isDefined || country.isDefined) option tr(
              th(trans.coach.location()),
              td(
                location.map { span(cls := "location")(_) },
                country.map { country =>
                  span(cls := "country")(
                    flagImage(country.code),
                    " ",
                    lila.user.Countries.name(country, ctx.lang),
                  )
                },
              ),
            ),
            c.coach.languages.nonEmpty option tr(
              th(languages()),
              td(c.coach.languages.map(LangList.name) mkString ", "),
            ),
            perfs.nonEmpty option tr(cls := "rating")(
              th(rating()),
              td(
                a(href := routes.User.show(c.user.username))(
                  perfs.map { showPerfRating(c.user, _) },
                ),
              ),
            ),
            c.coach.profile.hourlyRate.map { r =>
              tr(
                th(hourlyRate()),
                td(r),
              )
            },
            tr(cls := "available")(
              th(availability()),
              td(
                if (c.coach.available.value)
                  span(cls := "text", dataIcon := Icons.correct)(accepting())
                else notAccepting(),
              ),
            ),
          ),
        ),
        c.user.seenAt.map { seen =>
          p(cls := "seen")(trans.lastSeenActive(momentFromNow(seen)))
        },
        action,
      ),
    )
  }
}
