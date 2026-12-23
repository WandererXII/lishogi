package views
package html.puzzle

import controllers.routes

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.common.paginator.Paginator
import lila.puzzle.Puzzle
import lila.user.User

object submitted {

  def apply(
      query: String,
      user: Option[User],
      puzzles: Option[Paginator[Puzzle]],
      count: Option[Int],
  )(implicit
      ctx: Context,
  ) =
    views.html.base.layout(
      title = s"${trans.puzzle.submissions.txt()}${user.??(u => s" - ${u.username}")}",
      moreCss = cssTag("puzzle.page"),
      moreJs = infiniteScrollTag,
    )(
      main(cls := "page-menu")(
        bits.pageMenu("submitted"),
        div(cls := "page-menu__content puzzle-of-player box box-pad")(
          div(cls := "puzzle-of-player__top")(
            form(
              action := routes.Puzzle.submitted(),
              method := "get",
              cls    := "form3 puzzle-of-player__form complete-parent",
            )(
              st.input(
                name         := "name",
                value        := query,
                cls          := "form-control user-autocomplete",
                placeholder  := trans.lishogiUsername.txt(),
                autocomplete := "off",
                dataTag      := "span",
              ),
              submitButton(cls := "button")(trans.puzzle.searchPuzzles.txt()),
            ),
            ctx.isAuth option a(
              cls      := "button button-green text",
              dataIcon := Icons.createNew,
              href     := routes.Puzzle.newPuzzlesForm.url,
            )(trans.puzzle.submitNewPuzzles()),
          ),
          div(cls := "puzzle-of-player__results")(
            (user, puzzles) match {
              case (Some(usr), Some(pager)) =>
                if (pager.nbResults == 0 && ctx.is(usr))
                  p(
                    if (~count > 0)
                      trans.puzzle.submissionsBeingVerified.pluralSame(~count)
                    else trans.puzzle.noSubmissions(),
                  )
                else
                  frag(
                    p(
                      strong(
                        trans.puzzle.nbSubmittedByX
                          .plural(pager.nbResults, pager.nbResults.localize, showUsername(usr)),
                      ),
                    ),
                    p(strong(trans.puzzle.nbInQueue.pluralSame(~count))),
                    div(cls := "puzzle-of-player__pager infinitescroll")(
                      pager.currentPageResults.map { puzzle =>
                        div(cls := "puzzle-of-player__puzzle paginated")(
                          views.html.puzzle.bits.miniTag(
                            sfen = puzzle.sfenAfterInitialMove,
                            color = puzzle.color,
                            lastUsi = puzzle.lastUsi,
                          )(
                            a(
                              cls  := s"puzzle-of-player__puzzle__board",
                              href := routes.Puzzle.show(puzzle.id.value),
                            ),
                          ),
                          span(cls := "puzzle-of-player__puzzle__meta")(
                            span(cls := "puzzle-of-player__puzzle__id", s"#${puzzle.id}"),
                            span(cls := "puzzle-of-player__puzzle__rating", puzzle.glicko.intRating),
                          ),
                        )
                      },
                      pagerNext(
                        pager,
                        np => s"${routes.Puzzle.submitted(usr.username.some, np).url}",
                      ),
                    ),
                  )
              case (_, _) =>
                if (query.isEmpty && ctx.isAnon)
                  div(cls := "button-wrap")(
                    a(
                      cls  := "button",
                      href := routes.Auth.signup.url,
                    )(trans.signUp()),
                  )
                else p(trans.userNotFound())
            },
          ),
        ),
      ),
    )
}
