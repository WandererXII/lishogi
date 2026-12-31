package views.html
package account

import controllers.routes

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.pref.Pref
import lila.pref.PrefCateg

object pref {

  import trans.preferences._

  private def section(title: Option[Frag])(settings: Frag*) =
    st.section(cls := "prefs")(title map { h2(_) }, settings)

  private def toggle(key: String, name: Frag, value: Boolean) = {
    val id = s"pref_$key"
    div(cls := "pref")(
      label(cls := "pref__name", `for` := id)(name),
      form3.cmnToggle(id, key, value, value = "1"),
    )
  }

  private def radios(key: String, name: Frag, value: Int, options: Iterable[(Int, String)]) = {
    val id = s"pref_$key"
    div(cls := "pref pref--choice")(
      span(cls := "pref__name", st.id := id)(name),
      st.group(cls := "radio", role := "radiogroup", aria.labelledby := id)(
        options.map { case (v, text) =>
          div(
            input(
              st.id    := s"${id}_$v",
              tpe      := "radio",
              st.name  := key,
              st.value := v,
              (v == value) option st.checked,
            ),
            label(`for` := s"${id}_$v")(text),
          )
        }.toList,
      ),
    )
  }

  private def boardPrefs(p: Pref)(implicit ctx: Context) =
    frag(
      section(none)(
        radios("boardLayout", boardLayout(), p.boardLayout, translatedBoardLayoutChoices),
        radios("coords", boardCoordinates(), p.coords, translatedBoardCoordinateChoices),
        radios("animation", pieceAnimation(), p.animation, translatedAnimationChoices),
        radios(
          "resizeHandle",
          displayBoardResizeHandle(),
          p.resizeHandle,
          translatedBoardResizeHandleChoices,
        ),
        toggle("highlightLastDests", boardHighlightsLastDests(), p.highlightLastDests),
        toggle("highlightCheck", boardHighlightsCheck(), p.highlightCheck),
        toggle("handsBackground", handsBackground(), p.handsBackground),
        toggle("clearHands", clearHands(), p.clearHands),
      ),
      section(movingPieces().some)(
        radios("moveEvent", howDoYouMovePieces(), p.moveEvent, translatedMoveEventChoices),
        toggle("destination", pieceDestinations(), p.destination),
        toggle("dropDestination", dropDestinations(), p.dropDestination),
        toggle("squareOverlay", displayTouchSquareOverlay(), p.squareOverlay),
        toggle(
          "keyboardMove",
          inputMovesWithTheKeyboard(),
          p.keyboardMove == Pref.KeyboardMove.YES,
        ),
        // only stored in the browser, see account.ts
        toggle("scrollMoves", scrollOnTheBoardToReplayMoves(), value = true),
      ),
    )

  private def playersPrefs(p: Pref)(implicit ctx: Context) =
    section(none)(
      radios("colorName", colorName(), p.colorName, translatedColorNameChoices),
      toggle("noFlags", noFlags(), p.wantsNoFlags),
      toggle("noRanks", noRanks(), p.wantsNoRanks),
    )

  private def gamePrefs(p: Pref)(implicit ctx: Context) =
    frag(
      section(none)(
        toggle("premove", premovesPlayingDuringOpponentTurn(), p.premove),
        radios("replay", moveListWhilePlaying(), p.replay, translatedMoveListWhilePlayingChoices),
        radios("submitMove", moveConfirmation(), p.submitMove, submitMoveChoices),
        radios("takeback", takebacksWithOpponentApproval(), p.takeback, translatedTakebackChoices),
        radios("moretime", giveMoreTime(), p.moretime, translatedMoretimeChoices),
        toggle(
          "confirmResign",
          confirmResignationAndDrawOffers(),
          p.confirmResign == Pref.ConfirmResign.YES,
        ),
      ),
      section(shogiClock().some)(
        radios("clockAudible", audibleClocks(), p.clockAudible, translatedClockAudibleChoices),
        radios("clockTenths", tenthsOfSeconds(), p.clockTenths, translatedClockTenthsChoices),
        toggle("clockSound", soundWhenTimeGetsCritical(), p.clockSound),
      ),
    )

  private def privacyPrefs(p: Pref)(implicit ctx: Context) =
    section(none)(
      radios(
        "challenge",
        trans.letOtherPlayersChallengeYou(),
        p.challenge,
        translatedChallengeChoices,
      ),
      radios(
        "tourChallenge",
        s"${trans.letOtherPlayersChallengeYou.txt()} - ${trans.tournament.txt()}",
        p.tourChallenge,
        translatedTourChallengeChoices,
      ),
      radios("message", trans.letOtherPlayersMessageYou(), p.message, translatedMessageChoices),
      radios(
        "studyInvite",
        trans.letOtherPlayersInviteYouToStudy(),
        p.studyInvite,
        translatedStudyInviteChoices,
      ),
      toggle("follow", trans.letOtherPlayersFollowYou(), p.follow),
      toggle("insightsShare", trans.shareYourInsightsData(), p.insightsShare),
    )

  def apply(u: lila.user.User, p: Pref, categ: PrefCateg)(implicit ctx: Context) =
    account.layout(
      title = s"${bits.categName(categ)} - ${u.username} - ${preferences.txt()}",
      active = categ.slug,
    ) {
      div(cls := "account box box-pad")(
        h1(bits.categName(categ)),
        postForm(
          cls          := "autosubmit",
          action       := routes.Pref.formApply,
          autocomplete := "off",
        )(
          categ match {
            case PrefCateg.Board   => boardPrefs(p)
            case PrefCateg.Players => playersPrefs(p)
            case PrefCateg.Game    => gamePrefs(p)
            case PrefCateg.Privacy => privacyPrefs(p)
          },
        ),
      )
    }
}
