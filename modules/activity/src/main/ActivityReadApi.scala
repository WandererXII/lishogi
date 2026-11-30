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
      activities <-
        coll
          .find(byUser(u.id))
          .sort($sort desc ActivityFields.day)
          .cursor[Activity](ReadPreference.secondaryPreferred)
          .vector(recentNb)
          .dmap(_.filterNot(_.isEmpty))
          .mon(_.user segment "activity.raws")
      views <- activities.map { a =>
        one(a).mon(_.user segment "activity.view")
      }.sequenceFu
    } yield addSignup(u.createdAt, views.filterNot(_.isEmpty))

  private def one(a: Activity): Fu[ActivityView] =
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
      tours <- (a.games.isDefined || a.corres.isDefined) ?? {
        val dateRange = a.date -> a.date.plusDays(1)
        tourLeaderApi
          .finishedInRange(a.userId, dateRange)
          .dmap { entries =>
            entries.nonEmpty option ActivityView.Tours(
              nb = entries.size,
              best = entries
                .sortBy(_.rankRatio.value)(Ordering.Double.TotalOrdering)
                .take(activities.maxSubEntries),
            )
          }
          .mon(_.user segment "activity.tours")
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
