package controllers

import scala.concurrent.duration._

import play.api.mvc.Result
import views._

import lila.api.Context
import lila.app._
import lila.common.HTTPRequest
import lila.common.IpAddress
import lila.i18n.{ I18nKeys => trans }

final class Search(env: Env) extends LilaController(env) {

  def searchForm = env.gameSearch.forms.search

  private val SearchRateLimitPerIP = new lila.memo.RateLimit[IpAddress](
    credits = 50,
    duration = 5.minutes,
    key = "search.games.ip",
  )
  private val SearchConcurrencyLimitPerIP = new lila.memo.FutureConcurrencyLimit[IpAddress](
    key = "search.games.concurrency.ip",
    ttl = 10.minutes,
    maxConcurrency = 1,
  )

  // shared by every page that searches games
  private[controllers] def limitGameSearch(page: Int)(concurrent: => Fu[Result])(
      res: => Fu[Result],
  )(implicit ctx: Context): Fu[Result] =
    NotForBots {
      val ip   = HTTPRequest lastRemoteAddress ctx.req
      val cost = scala.math.sqrt(page.toDouble).toInt
      SearchRateLimitPerIP(ip, cost = cost) {
        SearchConcurrencyLimitPerIP(ip, limited = concurrent)(res)
      }(rateLimitedFu)
    }

  private[controllers] def concurrentSearchJson(implicit ctx: Context): Fu[Result] =
    TooManyRequests(jsonError(trans.search.oneSearchAtATime.txt())).fuccess

  private val maxPages = 100

  def index(p: Int) =
    OpenBody { implicit ctx =>
      val page = p atLeast 1
      Reasonable(page, maxPages) {
        implicit def req = ctx.body
        env.game.cached.nbTotal flatMap { nbGames =>
          def limited =
            negotiate(
              html = fuccess {
                val form = searchForm
                  .bindFromRequest()
                  .withError(key = "", message = trans.search.oneSearchAtATime.key)
                TooManyRequests(html.search.index(form, none, nbGames))
              },
              json = concurrentSearchJson,
            )
          limitGameSearch(page)(limited) {
            negotiate(
              html = searchForm
                .bindFromRequest()
                .fold(
                  failure => Ok(html.search.index(failure, none, nbGames)).fuccess,
                  data =>
                    data.nonEmptyQuery ?? { query =>
                      env.gameSearch.paginator(query, page) map {
                        reasonablePages(_, maxPages).some
                      }
                    } map { pager =>
                      Ok(html.search.index(searchForm fill data, pager, nbGames))
                    },
                ),
              json = searchForm
                .bindFromRequest()
                .fold(
                  _ => BadRequest(jsonError("Could not process search query")).fuccess,
                  data =>
                    data.nonEmptyQuery ?? { query =>
                      env.gameSearch.paginator(query, page) dmap {
                        reasonablePages(_, maxPages).some
                      }
                    } flatMap {
                      case Some(s) =>
                        env.api.userGameApi.jsPaginator(s) dmap {
                          Ok(_)
                        }
                      case None =>
                        BadRequest(jsonError("Could not process search query")).fuccess
                    },
                ),
            )
          }
        }
      }
    }
}
