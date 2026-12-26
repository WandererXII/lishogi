package controllers

import play.api.libs.json._

import lila.app._
import lila.common.HTTPRequest

final class Mobile(
    env: Env,
    accountC: => Account,
    apiC: => Api,
    challengeC: => Challenge,
    relationC: => Relation,
    streamerC: => Streamer,
    tournamentC: => Tournament,
    tvC: => Tv,
) extends LilaController(env) {

  private val nbGames = 10

  private def orEmpty[A](part: String, empty: => A)(res: Fu[A]): Fu[A] =
    res.logFailure(lila.log("mobile"), e => s"$part: ${e.getMessage}") recover {
      case _: Exception => empty
    }

  def home =
    Open { implicit ctx =>
      val tournaments =
        orEmpty("tournaments", Json.obj("featured" -> Json.arr()))(tournamentC.featuredJson)
      ctx.me.fold(tournaments map { t => Json.obj("tournaments" -> t) }) { me =>
        accountC.ownJson(me, withPlayban = true) zip
          orEmpty("recentGames", List.empty[JsObject]) {
            env.api.gameApiV2.recentLightGames(me, nbGames, me.some)
          } zip
          // not replaced by an empty list, as the app then forgets the games it has stored
          env.round.proxyRepo.urgentGames(me) zip
          orEmpty("challenges", Json.obj("in" -> Json.arr(), "out" -> Json.arr())) {
            challengeC.allJson(me)
          } zip
          orEmpty("inbox", 0)(env.msg.api.unreadCount(me)) zip
          orEmpty("friends", List.empty[JsObject])(relationC.onlineFollowing(me, 10)) zip
          tournaments map {
            case ((((((account, games), povs), challenges), unread), friends), tournaments) =>
              Json.obj(
                "account"      -> account,
                "recentGames"  -> games,
                "ongoingGames" -> accountC.nowPlayingJson(povs, 50),
                "challenges"   -> challenges,
                "tournaments"  -> tournaments,
                "inbox"        -> unread,
                "friends"      -> friends,
              )
          }
      } map { JsonOk(_).noCache }
    }

  def watch =
    Open { _ =>
      orEmpty[JsValue]("tv", Json.obj())(tvC.channelsJson) zip
        orEmpty("streamers", Json.arr())(streamerC.liveJson) map { case (tv, streamers) =>
          JsonOk(Json.obj("tv" -> tv, "streamers" -> streamers))
        }
    }

  def profile(username: String) =
    Open { implicit ctx =>
      apiC.UserActivityRateLimitPerIP(HTTPRequest lastRemoteAddress ctx.req, cost = 1) {
        env.user.repo named username flatMap {
          case None => notFoundJson()
          case Some(u) if u.disabled =>
            apiC.userJson(u, ctx.me, withCanChallenge = false) map { user =>
              JsonOk(
                Json.obj(
                  "profile"  -> user,
                  "activity" -> Json.arr(),
                  "games"    -> Json.arr(),
                  "status"   -> Json.obj(),
                ),
              )
            }
          case Some(u) =>
            apiC.userJson(u, ctx.me, withCanChallenge = true) zip
              apiC.activityJson(u) zip
              env.api.gameApiV2.recentLightGames(u, nbGames, ctx.me) zip
              playingJson(u.id) zip
              ctx.me.filter(u !=).?? { me => env.game.crosstableApi.justFetch(me.id, u.id) } map {
                case ((((user, activity), games), playing), crosstable) =>
                  import lila.game.JsonView.crosstableWrites
                  JsonOk(
                    Json
                      .obj(
                        "profile"  -> user,
                        "activity" -> activity,
                        "games"    -> games,
                        "status" -> (apiC.statusJson(u.light) - "playing").add("playing" -> playing),
                      )
                      .add("crosstable" -> crosstable),
                  )
              }
        }
      }(apiC.tooManyRequests.fuccess)
    }

  // an object, unlike the flag of /api/users/status
  private def playingJson(userId: lila.user.User.ID): Fu[Option[JsObject]] =
    env.round.playing(userId) ?? env.game.cached.lastPlayedPlayingId(userId) dmap {
      _ map { id => Json.obj("id" -> id) }
    }

  def sockets =
    Action {
      JsonOk(Json.obj("domains" -> env.net.socketDomains))
        .withHeaders(CACHE_CONTROL -> "public, max-age=600")
    }
}
