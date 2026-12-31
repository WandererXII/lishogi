package controllers

import play.api.libs.json.Json
import views._

import lila.app._
import lila.app.templating.Environment.tournamentIdToName
import lila.common.paginator.PaginatorJson
import lila.tournament.JsonView.arrangementWithTour

final class UserTournament(env: Env) extends LilaController(env) {

  def ofPlayer(path: String, name: Option[String] = none, page: Int = 1) =
    Open { implicit ctx =>
      Reasonable(page) {
        val fixed: Option[String] = name.map(_.trim).filter(_.nonEmpty)
        val query                 = ~fixed
        fixed.fold(fuccess(ctx.me))(env.user.repo.enabledNamed) flatMap { userOpt =>
          userOpt.fold {
            val allPaths = List("recent", "best", "chart", "created", "upcoming")
            def empty    = fuccess(Ok(html.tournament.user.bits.empty(query, path)))
            if (path == "upcoming")
              negotiate(
                html = empty,
                json = if (ctx.isAuth) notFoundJson() else authenticationFailed,
              )
            else if (allPaths contains path) empty
            else notFound
          } { user =>
            path match {
              case "recent" =>
                env.tournament.leaderboardApi
                  .recentByUser(user, page)
                  .dmap(reasonablePages(_))
                  .map { pager =>
                    Ok(html.tournament.user.bits.recent(query, user, pager))
                  }
              case "best" =>
                env.tournament.leaderboardApi.bestByUser(user, page).dmap(reasonablePages(_)).map {
                  pager =>
                    Ok(html.tournament.user.bits.best(query, user, pager))
                }
              case "chart" =>
                env.tournament.leaderboardApi.chart(user).map { data =>
                  Ok(html.tournament.user.chart(query, user, data))
                }
              case "created" =>
                env.tournament.api.byOwnerPager(user, page).dmap(reasonablePages(_)).map { pager =>
                  Ok(html.tournament.user.created(query, user, pager))
                }
              case "upcoming" if ctx is user =>
                env.tournament.api.upcomingByPlayerPager(user, page).flatMap { pager =>
                  negotiate(
                    html = Ok(html.tournament.user.upcoming(query, user, pager)).fuccess,
                    json = Ok(
                      Json.obj(
                        "paginator" -> PaginatorJson(
                          pager.mapResults(env.tournament.apiJsonView.baseJson),
                        ),
                      ),
                    ).fuccess,
                  )
                }
              case _ => notFound
            }
          }
        }
      }
    }

  def bc(path: String, name: String) =
    Action {
      MovedPermanently(routes.UserTournament.ofPlayer(path, name.some).url)
    }

  def arrangements(order: String, page: Int) =
    AuthBody { implicit ctx => implicit me =>
      Reasonable(page) {
        val pager =
          if (order == "updated") env.tournament.api.arrangemenstUpdated(me, page)
          else env.tournament.api.arrangementsUpcoming(me, page)
        for {
          p <- pager.dmap(reasonablePages(_))
          _ <- env.user.lightUserApi preloadMany p.currentPageResults.flatMap(_.userIds)
          _ <- env.tournament.cached.nameCache preloadMany {
            p.currentPageResults.map(_.tourId -> ctxLang)
          }
          res <- negotiate(
            html = Ok(html.tournament.user.arrangements.paginated(p, order)).fuccess,
            json = Ok(
              Json.obj(
                "paginator" -> PaginatorJson(p.mapResults { arr =>
                  arrangementWithTour(
                    arr,
                    tournamentIdToName(arr.tourId),
                    env.user.lightUserApi.syncFallback,
                  )
                }),
              ),
            ).fuccess,
          )
        } yield res
      }
    }
}
