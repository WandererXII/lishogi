package views.html.puzzle

import controllers.routes
import play.api.data.Form

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._

object form {

  def apply(form: Form[_])(implicit
      ctx: Context,
  ) =
    views.html.base.layout(
      title = trans.puzzle.submitNewPuzzles.txt(),
      moreCss = cssTag("misc.form3-captcha"),
    ) {
      main(cls := "page-small box box-pad report")(
        h1(trans.puzzle.submitNewPuzzles()),
        div(
          frag(
            trans.puzzle.submitIntro(),
            br,
            strong(trans.puzzle.submitOneSolution()),
            br,
            trans.puzzle.submitQueue(),
            br,
            trans.puzzle.submitRejection(),
            br,
            trans.puzzle.submitAuthorship(),
          ),
        ),
        postForm(
          cls    := "form3",
          action := s"${routes.Puzzle.addPuzzles}",
        )(
          form3.globalError(form),
          form3.group(
            form("sfens"),
            trans.puzzle.puzzlesInSfen(),
            help = trans.puzzle.oneSfenPerLineX(5).some,
          )(
            form3.textarea(_)(rows := 5),
          ),
          form3.group(
            form("source"),
            trans.puzzle.source(),
            help = trans.puzzle.sourceHelp().some,
          )(form3.input(_)),
          form3.actions(
            a(href := routes.Puzzle.home)(trans.cancel()),
            form3.submit(trans.send()),
          ),
        ),
      )
    }

}
