package lila.activity

import org.joda.time.Interval

import lila.activity.activities._
import lila.activity.model._
import lila.game.LightPov
import lila.simul.Simul
import lila.study.Study
import lila.tournament.LeaderboardApi.{ Entry => TourEntry }

case class ActivityView(
    interval: Interval,
    games: Option[Games] = None,
    puzzles: Option[Puzzles] = None,
    storm: Option[Storm] = None,
    simuls: Option[List[Simul]] = None,
    patron: Option[Patron] = None,
    posts: Option[Map[lila.forum.Topic, List[lila.forum.Post]]] = None,
    corresMoves: Option[(Int, List[LightPov])] = None,
    corresEnds: Option[List[ActivityView.CorresEnds]] = None,
    follows: Option[Follows] = None,
    studies: Option[List[Study.IdName]] = None,
    teams: Option[Teams] = None,
    tours: Option[ActivityView.Tours] = None,
    stream: Boolean = false,
    signup: Boolean = false,
) {

  // true when nothing is left to show, e.g. all posts were filtered out for the viewer
  def isEmpty =
    !stream && !signup && List(
      games,
      puzzles,
      storm,
      simuls,
      patron,
      posts,
      corresMoves,
      corresEnds,
      follows,
      studies,
      teams,
      tours,
    ).forall(_.isEmpty)
}

object ActivityView {

  case class CorresEnds(perf: lila.rating.PerfType, score: Score, povs: List[LightPov])

  // host: aggregate of all pairings, participant: own game only
  def simulScore(s: Simul, userId: lila.user.User.ID): Score =
    if (s.isHost(userId)) Score(s.wins, s.losses, s.draws, none)
    else
      s.pairings
        .find(p => p.is(userId) && p.finished && p.status != shogi.Status.Aborted)
        .fold(Score(0, 0, 0, none))(p => Score.make(p.wins, none))

  case class Tours(
      nb: Int,
      best: List[TourEntry],
  )
}
