package views.html
package study

import controllers.routes

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.study.Study

object create {

  def apply(
      data: lila.study.StudyForm.importGame.Data,
      owner: List[Study.RecentStudy],
      contrib: List[Study.RecentStudy],
  )(implicit ctx: Context) =
    views.html.base.layout(
      title = trans.toStudy.txt(),
      moreCss = cssTag("analyse.study.create"),
    ) {
      main(cls := "study-create box box-pad")(
        h1(
          data.sfen.map { sf =>
            a(
              href     := routes.Editor.parseArg(s"${data.variant.key}/${sf.value}").url,
              dataIcon := Icons.left,
              cls      := "text",
            )
          },
          trans.study.whereDoYouWantToStudyThat(),
        ),
        postForm(action := routes.Study.create)(
          input(tpe := "hidden", name := "gameId", value      := data.gameId),
          input(tpe := "hidden", name := "orientation", value := data.orientationStr),
          input(tpe := "hidden", name := "sfen", value        := data.sfen.map(_.value)),
          input(tpe := "hidden", name := "notation", value    := data.notationStr),
          input(tpe := "hidden", name := "variant", value     := data.variantStr),
          submitButton(
            name     := "as",
            value    := "study",
            cls      := "study-create__new button text",
            dataIcon := Icons.createNew,
          )(trans.study.createStudy()),
          div(cls := "study-create__lists")(
            studies(trans.study.myStudies(), owner),
            studies(trans.study.studiesIContributeTo(), contrib),
          ),
        ),
      )
    }

  private def studies(title: Frag, list: List[Study.RecentStudy])(implicit ctx: Context) =
    list.nonEmpty option st.section(
      h2(title),
      div(cls := "study-create__list")(list map studyButton),
    )

  private def studyButton(s: Study.RecentStudy)(implicit ctx: Context) =
    submitButton(name := "as", value := s.id.value, cls := "study-create__study")(
      spriteSvg("study", s.icon.getOrElse("study")),
      span(cls := "name")(s.name.value),
      (s.visibility == Study.Visibility.Private) option
        iconTag(Icons.lock)(cls := "private", ariaTitle(trans.study.`private`.txt())),
      momentFromNow(s.updatedAt),
    )
}
