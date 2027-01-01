package views
package html.tournament

import controllers.routes
import views.html.base.bits.metaRow
import views.html.base.bits.sfenAnalysisLink

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.common.String.html.richText
import lila.tournament.Tournament
import lila.tournament.TournamentShield

object side {

  private val separator = " · "

  def apply(
      tour: Tournament,
      verdicts: lila.tournament.Condition.All.WithVerdicts,
      streamers: List[lila.user.User.ID],
      shieldOwner: Option[TournamentShield.OwnerId],
      chat: Boolean,
  )(implicit ctx: Context) =
    frag(
      div(cls := "side-meta tour__meta")(
        div(cls := "side-meta__head")(
          tournamentIconTag(tour),
          div(cls := "side-meta__setup")(
            p(cls := "setup")(
              tour.timeControl.show,
              separator,
              views.html.game.bits.variantLink(tour.variant, tour.perfType.some),
              tour.position.isDefined ?? s"$separator${trans.thematic.txt()}",
            ),
            p(
              tour.mode.fold(trans.casualTournament, trans.ratedTournament)(),
              separator,
              tour.format.trans,
            ),
          ),
          (isGranted(_.ManageTournament) || (ctx.userId
            .exists(tour.isOrganizer) && !tour.isFinished)) option a(
            cls      := "side-meta__edit",
            href     := routes.Tournament.edit(tour.id),
            title    := trans.edit.txt(),
            dataIcon := Icons.gear,
          ),
        ),
        ctx.userId.exists(tour.isOrganizer) option div(cls := "tour-creator-buttons")(
          button(cls := "button button-thin button-clear manage-players")(
            trans.managePlayers(),
          ),
          tour.teamBattle.isDefined option a(
            cls  := "button button-thin button-clear tour-team-edit",
            href := routes.Tournament.teamBattleEdit(tour.id),
          )(
            trans.team.editTeamBattle(),
          ),
          (ctx.userId.exists(tour.isCreator) && !tour.isFinished) option frag(
            button(cls := "button button-thin button-clear co-organizers")(
              trans.coOrganizers(),
            ),
            tag("template")(cls := "co-organizers-form")(
              views.html.tournament.form.coOrganizers(tour),
            ),
          ),
          ctx.userId.exists(tour.isCoOrganizer) option postForm(
            action := routes.Tournament.leaveCoOrganizers(tour.id),
          )(
            submitButton(cls := "button button-thin button-clear button-red confirm")(
              trans.stopCoOrganizing(),
            ),
          ),
        ),
        dl(cls := "side-meta__info")(
          !tour.isScheduled option metaRow(
            trans.organizer(),
            showUsernameById(tour.createdBy.some),
          ),
          tour.coOrganizers.nonEmpty option metaRow(
            trans.coOrganizers(),
            fragList(tour.coOrganizers.map(id => showUsernameById(id.some))),
          ),
          metaRow(trans.startDate(), absClientDateTime(tour.startsAt), "tour__meta__date"),
          metaRow(trans.endDate(), absClientDateTime(tour.finishesAt), "tour__meta__date"),
          tour.position.map { sfen =>
            metaRow(
              trans.fromPosition(),
              sfenAnalysisLink(tour.variant, sfen),
            )
          },
        ),
        tour.teamBattle map { battle =>
          st.section(cls := "team-battle")(
            p(cls := "team-battle__title text", dataIcon := Icons.banner)(
              trans.team.battleOfXTeamsYLeaders(battle.teams.size, battle.nbLeaders),
            ),
          )
        },
        tour.spotlight map { s =>
          st.section(
            lila.common.String.html.markdownLinks(s.description),
            shieldOwner map { owner =>
              p(cls := "defender")(
                s"${trans.arena.defender.txt()}:",
                showUsernameById(owner.value.some),
              )
            },
          )
        },
        verdicts.relevant option st.section(
          cls := List(
            "conditions" -> true,
            "accepted"   -> (ctx.isAuth && verdicts.accepted),
            "refused"    -> (ctx.isAuth && !verdicts.accepted),
          ),
        )(
          (verdicts.list.sizeIs < 2) option p(trans.conditionOfEntry()),
          verdicts.list map { v =>
            p(
              cls := List(
                "condition text" -> true,
                "accepted"       -> v.verdict.accepted,
                "refused"        -> !v.verdict.accepted,
              ),
            )(v.condition match {
              case lila.tournament.Condition.TeamMember(teamId, teamName) =>
                trans.mustBeInTeam(teamLink(teamId, teamName, withIcon = false))
              case c => c.name(tour.perfType)
            })
          },
        ),
        (tour.isArena && (tour.noBerserk || tour.noStreak) || tour.proMode) option st.section(
          tour.isArena && tour.noBerserk option p(cls := "text", dataIcon := Icons.berserk)(
            trans.arena.noBerserkAllowed(),
          ),
          tour.isArena && tour.noStreak option p(cls := "text", dataIcon := Icons.streak)(
            trans.arena.noArenaStreaks(),
          ),
          tour.proMode option p(cls := "text", dataIcon := Icons.crown)(
            trans.proMode(),
          ),
        ),
        // always rendered, the client fills it in when the description is edited
        st.section(cls := s"tour__desc${tour.description.isEmpty ?? " none"}")(
          p(tour.description.map(richText(_))),
        ),
        tour.looksLikePrize option bits.userPrizeDisclaimer,
        (tour.hasArrangements && ctx.pref.tourChallenge != lila.pref.Pref.Challenge.ALWAYS) option a(
          cls      := "text challenge-warning",
          href     := routes.Pref.form("privacy"),
          dataIcon := Icons.warning,
        )(
          trans.cannotReceiveChallenges(),
        ),
      ),
      views.html.streamer.bits.contextualWrap(streamers),
      chat option views.html.chat.frag,
    )

}
