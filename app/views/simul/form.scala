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
      main(cls := "box box-pad page-small simul-form")(
        h1(trans.hostANewSimul()),
        postForm(cls := "form3", action := routes.Simul.create)(
          br,
          p(trans.whenCreateSimul()),
          br,
          br,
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
      main(cls := "box box-pad page-small simul-form")(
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
  ) = {
    import lila.simul.SimulForm._
    frag(
      globalError(form),
      form3.group(form("name"), trans.name()) { f =>
        div(
          form3.input(f),
          br,
          small(cls := "form-help")(trans.inappropriateNameWarning()),
        )
      },
      form3.group(form("variants"), trans.simulVariantsHint()) { _ =>
        frag(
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
          ),
        )
      },
      form3.split(
        form3.group(
          form("clockTime"),
          trans.clockInitialTime(),
          help = trans.simulClockHint().some,
          half = true,
        )(form3.select(_, clockTimes.map(min => (min, trans.nbMinutes.pluralSameTxt(min))))),
        form3.group(
          form("clockByoyomi"),
          trans.clockByoyomi(),
          half = true,
        )(form3.select(_, translatedSeconds(clockByoyomi, forceSeconds = true))),
      ),
      form3.split(
        form3.group(
          form("clockIncrement"),
          trans.clockIncrement(),
          half = true,
        )(form3.select(_, translatedSeconds(clockIncrements, forceSeconds = true))),
        form3.group(
          form("periods"),
          trans.numberOfByoyomiPeriods(),
          half = true,
        )(form3.select(_, periods.map(v => (v, v.toString)))),
      ),
      form3.split(
        form3.group(
          form("clockExtra"),
          trans.simulHostExtraTime(),
          help = trans.simulAddExtraTime().some,
          half = true,
        )(
          form3.select(_, clockExtras.map(min => (min, trans.nbMinutes.pluralSameTxt(min)))),
        ),
        form3.group(form("color"), trans.hostColorForEachGame(), half = true)(
          form3.select(
            _,
            colors.map { c =>
              c -> (c match {
                case "sente" =>
                  s"${standardColorName(shogi.Sente)}/${handicapColorName(shogi.Sente)}"
                case "gote" => s"${standardColorName(shogi.Gote)}/${handicapColorName(shogi.Gote)}"
                case _      => trans.randomColor.txt()
              })
            },
          ),
        ),
      ),
      form3.split(
        (teams.nonEmpty) ?? {
          form3.group(form("team"), trans.onlyMembersOfTeam(), half = true)(
            form3.select(_, List(("", trans.noRestriction.txt())) ::: teams.map(_.pair)),
          )
        },
        form3.group(
          form("position"),
          trans.startPosition(),
          klass = "position",
          half = true,
          help = frag(
            views.html.tournament.form.positionInputHelp,
          ).some,
        )(form3.input(_)),
      ),
      form3.group(
        form("estimatedStartAt"),
        trans.estimatedStart(),
        half = true,
      )(form3.flatpickr(_)),
      form3.group(
        form("text"),
        trans.simulDescription(),
        help = trans.anythingTellParticipants().some,
      )(form3.textarea(_)(rows := 10)),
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
}
