package views.html.simul

import controllers.routes
import play.api.data.Form

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.hub.LightTeam
import lila.simul.Simul
import lila.simul.SimulForm

object form {

  def create(form: Form[SimulForm.Setup], teams: List[LightTeam])(implicit
      ctx: Context,
  ) =
    views.html.base.layout(
      title = trans.hostANewSimul.txt(),
      moreCss = cssTag("simul.form"),
      moreJs = frag(flatpickrTag, jsTag("simul.form")),
    ) {
      main(cls := "box box-pad simul-form")(
        h1(trans.hostANewSimul()),
        postForm(cls := "form3", action := routes.Simul.create)(
          p(trans.whenCreateSimul()),
          formContent(form, teams),
          form3.actions(
            a(href := routes.Simul.home)(trans.cancel()),
            form3.submit(trans.hostANewSimul(), icon = Icons.trophy.some), // todo
          ),
        ),
      )
    }

  def edit(form: Form[SimulForm.Setup], teams: List[LightTeam], simul: Simul)(implicit
      ctx: Context,
  ) = {
    val title = s"${trans.edit.txt()} - ${trans.xSimul.txt(simul.name)}"
    views.html.base.layout(
      title = title,
      moreCss = cssTag("simul.form"),
      moreJs = frag(flatpickrTag, jsTag("simul.form")),
    ) {
      main(cls := "box box-pad simul-form")(
        h1(title),
        postForm(cls := "form3", action := routes.Simul.update(simul.id))(
          formContent(form, teams),
          form3.actions(
            a(href := routes.Simul.show(simul.id))(trans.cancel()),
            form3.submit(trans.save(), icon = Icons.trophy.some),
          ),
        ),
      )
    }
  }

  private def formContent(form: Form[SimulForm.Setup], teams: List[LightTeam])(implicit
      ctx: Context,
  ) =
    frag(
      globalError(form),
      simulFields(form),
      gameFields(form),
      clockFields(form),
      teams.nonEmpty option conditionFields(form, teams),
      featuresFields(form),
    )

  private def simulFields(form: Form[SimulForm.Setup])(implicit ctx: Context) =
    form3.fieldset(trans.simultaneousExhibition.txt(), toggle = true.some)(
      form3.split(
        form3.group(
          form("name"),
          trans.name(),
          help = trans.inappropriateNameWarning().some,
          half = true,
        )(form3.input(_)),
        form3.group(
          form("estimatedStartAt"),
          trans.estimatedStart(),
          half = true,
        )(form3.flatpickr(_)),
      ),
      form3.group(
        form("text"),
        trans.simulDescription(),
        help = trans.anythingTellParticipants().some,
      )(form3.textarea(_)(rows := 5)),
    )

  private def gameFields(form: Form[SimulForm.Setup])(implicit ctx: Context) =
    form3.fieldset(trans.games.txt(), toggle = true.some)(
      form3.group(form("variants"), trans.simulVariantsHint()) { _ =>
        div(cls := "variants")(
          views.html.setup.filter.renderCheckboxes(
            form,
            "variants",
            translatedVariantChoices,
            checks = form.value
              .fold(
                form.data.filter(_._1 startsWith "variants").map(_._2),
              )(_.variants.map(_.toString))
              .toSet,
          ),
        )
      },
      form3.split(
        form3.group(form("color"), trans.hostColorForEachGame(), half = true)(
          form3.select(
            _,
            SimulForm.colors.map { c =>
              c -> (c match {
                case "sente" =>
                  s"${standardColorName(shogi.Sente)}/${handicapColorName(shogi.Sente)}"
                case "gote" => s"${standardColorName(shogi.Gote)}/${handicapColorName(shogi.Gote)}"
                case _      => trans.randomColor.txt()
              })
            },
          ),
        ),
        form3.group(
          form("position"),
          trans.startPosition(),
          klass = "position",
          half = true,
          help = views.html.tournament.form.positionInputHelp.some,
        )(form3.input(_)),
      ),
    )

  private def clockFields(form: Form[SimulForm.Setup])(implicit ctx: Context) = {
    import lila.simul.SimulForm._
    form3.fieldset(trans.clock.txt(), toggle = true.some)(
      form3.split(
        form3.group(
          form("clockTime"),
          trans.clockInitialTime(),
          help = trans.simulClockHint().some,
          half = true,
        )(form3.select(_, clockTimes.map(min => (min, trans.nbMinutes.pluralSameTxt(min))))),
        form3.group(
          form("clockExtra"),
          trans.simulHostExtraTime(),
          help = trans.simulAddExtraTime().some,
          half = true,
        )(
          form3.select(_, clockExtras.map(min => (min, trans.nbMinutes.pluralSameTxt(min)))),
        ),
      ),
      form3.split(
        form3.group(
          form("clockByoyomi"),
          trans.clockByoyomi(),
          half = true,
        )(form3.select(_, translatedSeconds(clockByoyomi, forceSeconds = true))),
        form3.group(
          form("periods"),
          trans.numberOfByoyomiPeriods(),
          half = true,
        )(form3.select(_, periods.map(v => (v, v.toString)))),
      ),
      form3.split(
        form3.group(
          form("clockIncrement"),
          trans.clockIncrement(),
          half = true,
        )(form3.select(_, translatedSeconds(clockIncrements, forceSeconds = true))),
      ),
    )
  }

  private def conditionFields(form: Form[SimulForm.Setup], teams: List[LightTeam])(implicit
      ctx: Context,
  ) =
    form3.fieldset(
      trans.entryConditions.txt(),
      toggle = (form("team").value.exists(_.nonEmpty) || form("team").hasErrors).some,
    )(
      form3.split(
        form3.group(form("team"), trans.onlyMembersOfTeam(), half = true)(
          form3.select(_, List(("", trans.noRestriction.txt())) ::: teams.map(_.pair)),
        ),
      ),
    )

  private def featuresFields(form: Form[SimulForm.Setup])(implicit ctx: Context) =
    form3.fieldset(trans.features.txt(), toggle = form("proMode").value.has("true").some)(
      form3.split(
        form3.checkbox(
          form("proMode"),
          trans.proMode(),
          help = trans.proModeDescription().some,
          half = true,
        ),
      ),
    )
}
