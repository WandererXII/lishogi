package lila.activity

import org.joda.time.DateTime
import org.joda.time.Interval
import reactivemongo.api.ReadPreference

import lila.db.dsl._
import lila.game.LightPov
import lila.rating.PerfType
import lila.user.User

final class ActivityReadApi(
    coll: Coll,
    gameRepo: lila.game.GameRepo,
    postApi: lila.forum.PostApi,
    simulApi: lila.simul.SimulApi,
    studyApi: lila.study.StudyApi,
    tourLeaderApi: lila.tournament.LeaderboardApi,
    teamApi: lila.team.TeamApi,
    getTeamName: lila.team.GetTeamName,
)(implicit ec: scala.concurrent.ExecutionContext) {

  import BSONHandlers._
  import model._

  private val recentNb = 3 * 7 // 3 weeks

  def recent(u: User): Fu[Vector[ActivityView]] =
    for {
      stored <-
        coll
          .find(byUser(u.id))
          .sort($sort desc ActivityFields.day)
          .cursor[Activity](ReadPreference.secondaryPreferred)
          .vector(recentNb)
          .mon(_.user segment "activity.raws")
      activities = stored.filterNot(_.isEmpty)
      // tournament results are not stored in activities: show each on the day it ended,
      // also when the user has no stored activity (or no game) that day
      // with a full page, stop at the oldest shown day; otherwise go back as far as activities are kept
      since = stored.lastOption
        .filter(_ => stored.sizeIs >= recentNb)
        .fold(DateTime.now.minusDays(Activity.expireAfterDays).withTimeAtStartOfDay)(_.date)
      tours <- toursByDay(u.id, since)
      views <- activities.map { a =>
        one(a, tours.get(a.date.getMillis)).mon(_.user segment "activity.view")
      }.sequenceFu
      storedDays = activities.map(_.date.getMillis).toSet
      tourDays = tours.collect {
        case (day, t) if !storedDays(day) =>
          val date = new DateTime(day)
          ActivityView(interval = new Interval(date, date plusDays 1), tours = t.some)
      }
      all = (views.filterNot(_.isEmpty) ++ tourDays).sortBy(-_.interval.getStartMillis)
    } yield addSignup(u.createdAt, all)

  // keyed by the millis of the start of the day the tournament ended
  private def toursByDay(userId: User.ID, since: DateTime): Fu[Map[Long, ActivityView.Tours]] =
    tourLeaderApi
      .finishedInRange(userId, since -> DateTime.now.plusDays(1).withTimeAtStartOfDay)
      .dmap {
        _.groupBy(_.date.withTimeAtStartOfDay.getMillis).view
          .mapValues { entries =>
            ActivityView.Tours(
              nb = entries.size,
              best = entries
                .sortBy(_.rankRatio.value)(Ordering.Double.TotalOrdering)
                .take(activities.maxSubEntries),
            )
          }
          .toMap
      }
      .mon(_.user segment "activity.tours")

  private def one(a: Activity, tours: Option[ActivityView.Tours]): Fu[ActivityView] =
    for {
      posts <- a.posts ?? { p =>
        postApi
          .liteViewsByIds(p.value.map(_.value))
          .mon(_.user segment "activity.posts") dmap some
      }
      postView = posts.map { p =>
        p.groupBy(_.topic)
          .view
          .mapValues { posts =>
            posts.view.map(_.post).sortBy(_.createdAt).toList
          }
          .toMap
      } filter (_.nonEmpty)
      corresMoves <- a.corres ?? { corres =>
        getLightPovs(a.userId, corres.movesIn) dmap {
          _.map(corres.moves -> _)
        }
      }
      corresEnds <- a.corres ?? { corres =>
        getLightPovs(a.userId, corres.end) dmap {
          _.map { povs =>
            // one entry per perf, variants are rated separately
            povs
              .groupBy(pov => PerfType.from(pov.game.variant, hasClock = false))
              .map { case (pt, povs) =>
                // corres.end is newest first, the score folds oldest first
                ActivityView.CorresEnds(pt, Score.make(povs.reverse), povs)
              }
              .toList
              .sortBy(-_.score.size)
          }
        }
      }
      simuls <-
        a.simuls
          .?? { simuls =>
            simulApi byIds simuls.value.map(_.value) dmap some
          }
          .map(_ filter (_.nonEmpty))
      studies <-
        a.studies
          .?? { studies =>
            studyApi publicIdNames studies.value dmap some
          }
          .map(_ filter (_.nonEmpty))
      // only teams the user is still a member of, enabled and not deleted
      teams <- a.teams ?? { t =>
        t.value
          .map { id =>
            teamApi.belongsTo(id, a.userId) dmap { member =>
              (member && getTeamName(id).isDefined) option id
            }
          }
          .sequenceFu
          .dmap { ids => activities.Teams(ids.flatten).some.filter(_.value.nonEmpty) }
      }
    } yield ActivityView(
      interval = a.interval,
      games = a.games,
      puzzles = a.puzzles,
      storm = a.storm,
      posts = postView,
      simuls = simuls,
      patron = a.patron,
      corresMoves = corresMoves,
      corresEnds = corresEnds,
      follows = a.follows,
      studies = studies,
      teams = teams,
      tours = tours,
      stream = a.stream,
    )

  private def addSignup(at: DateTime, recent: Vector[ActivityView]) = {
    val (found, views) = recent.foldLeft(false -> Vector.empty[ActivityView]) {
      case ((false, as), a) if a.interval contains at => (true, as :+ a.copy(signup = true))
      case ((found, as), a)                           => (found, as :+ a)
    }
    if (!found && views.sizeIs < recentNb && DateTime.now.minusDays(recentNb + 1).isBefore(at))
      views :+ ActivityView(
        interval = new Interval(at.withTimeAtStartOfDay, at.withTimeAtStartOfDay plusDays 1),
        signup = true,
      )
    else views
  }

  private def getLightPovs(userId: User.ID, gameIds: List[GameId]): Fu[Option[List[LightPov]]] =
    gameIds.nonEmpty ?? {
      gameRepo.light.gamesFromSecondary(gameIds.map(_.value)).dmap {
        _.flatMap { LightPov.ofUserId(_, userId) }.some.filter(_.nonEmpty)
      }
    }
}
