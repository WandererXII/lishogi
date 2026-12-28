package views.html.challenge

import controllers.routes

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.challenge.Challenge
import lila.challenge.Challenge.Status

object theirs {

  def apply(
      c: Challenge,
      json: play.api.libs.json.JsObject,
      user: Option[lila.user.User],
      color: Option[shogi.Color],
      error: Option[String],
  )(implicit ctx: Context) =
    views.html.base.layout(
      title = challengeTitle(c),
      openGraph = challengeOpenGraph(c).some,
      moreJs = bits.js(c, json, color),
      moreCss = cssTag("challenge.page"),
    ) {
      main(cls := "challenge-page challenge-theirs box box-pad")(
        c.status match {
          case Status.Created | Status.Offline =>
            frag(
              h1(
                if (c.isOpen) trans.openChallenge.txt()
                else
                  user.fold[Frag](anonSpan) { u =>
                    val perf = u.perfs(c.perfType)
                    frag(
                      showUsername(u, rating = perf.established option perf.intRating),
                      " (",
                      perf.glicko.display,
                      ")",
                    )
                  },
              ),
              bits.details(c, mine = false),
              c.initialSfen.map { sfen =>
                bits.boardPreview(c, sfen, mine = false)
              },
              if (color.map(Challenge.ColorChoice.apply).has(c.colorChoice))
                badTag(
                  // very rare message, don't translate
                  s"You have the wrong color link for this open challenge. The ${color.??(_.name)} player has already joined.",
                )
              else if (c.destUserId.exists(destId => ctx.userId.exists(destId !=)))
                div(cls := "waiting")(
                  showUsernameById(c.destUserId),
                  span(trans.waitingForOpponent()),
                )
              else if (ctx.isAuth || (c.anonCanJoin && c.destUser.isEmpty)) {
                frag(
                  (c.mode.rated && c.unlimited) option
                    badTag(trans.bewareTheGameIsRatedButHasNoClock()),
                  error.map { badTag(_) },
                  postForm(
                    cls    := "accept",
                    action := routes.Challenge.accept(c.id, color.map(_.name)),
                  )(
                    submitButton(cls := "text button button-fat", dataIcon := Icons.play)(
                      trans.joinTheGame(),
                    ),
                  ),
                )
              } else
                frag(
                  hr,
                  badTag(
                    c.mode.rated option p(trans.rated.txt()),
                    !c.hasClock option p(trans.correspondence.txt()),
                    p(
                      a(
                        cls := "button",
                        href := s"${routes.Auth.login}?referrer=${urlencode(
                            s"${routes.Round.gameOrChallengeDefault(c.id)}${color
                                .??(cl => s"?color=${cl.name}")}",
                          )}",
                      )(trans.signIn()),
                    ),
                  ),
                ),
            )
          case Status.Declined =>
            div(cls := "follow-up")(
              h1(trans.challengeDeclined()),
              bits.details(c, mine = false),
              bits.failButton(c),
            )
          case Status.Accepted =>
            div(cls := "follow-up")(
              h1(trans.challengeAccepted()),
              bits.details(c, mine = false),
              a(
                id   := "challenge-redirect",
                href := routes.Round.gameOrChallengeDefault(c.id),
                cls  := "button button-fat",
              )(
                trans.joinTheGame(),
              ),
            )
          case Status.Canceled =>
            div(cls := "follow-up")(
              h1(trans.challengeCanceled()),
              bits.details(c, mine = false),
              bits.failButton(c),
            )
        },
      )
    }
}
