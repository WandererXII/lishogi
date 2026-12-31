package views.html.oAuth

import play.api.i18n.Lang

import lila.app.ui.ScalatagsTemplate._
import lila.oauth.OAuthScope

object bits {

  import trans.oauth._

  def scopeName(scope: OAuthScope)(implicit lang: Lang): String =
    scope match {
      case OAuthScope.Preference.Read  => scopePreferenceRead.txt()
      case OAuthScope.Preference.Write => scopePreferenceWrite.txt()
      case OAuthScope.Email.Read       => scopeEmailRead.txt()
      case OAuthScope.Challenge.Read   => scopeChallengeRead.txt()
      case OAuthScope.Challenge.Write  => scopeChallengeWrite.txt()
      case OAuthScope.Study.Read       => scopeStudyRead.txt()
      case OAuthScope.Study.Write      => scopeStudyWrite.txt()
      case OAuthScope.Tournament.Write => scopeTournamentWrite.txt()
      case OAuthScope.Puzzle.Read      => scopePuzzleRead.txt()
      case OAuthScope.Team.Read        => scopeTeamRead.txt()
      case OAuthScope.Team.Write       => scopeTeamWrite.txt()
      case OAuthScope.Msg.Write        => scopeMsgWrite.txt()
      case OAuthScope.Board.Play       => scopeBoardPlay.txt()
      case OAuthScope.Bot.Play         => scopeBotPlay.txt()
      case OAuthScope.Web.Login        => scopeWebLogin.txt()
      case OAuthScope.Web.Mobile       => scopeWebMobile.txt()
    }

  def scopeNames(scopes: List[OAuthScope])(implicit lang: Lang): String =
    scopes.map(scopeName(_)).mkString(", ")
}
