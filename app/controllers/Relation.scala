package controllers

import play.api.libs.json.JsObject
import play.api.libs.json.Json
import views._

import lila.api.Context
import lila.app._
import lila.common.config.MaxPerSecond
import lila.common.paginator.AdapterLike
import lila.common.paginator.Paginator
import lila.common.paginator.PaginatorJson
import lila.relation.Related
import lila.relation.RelationStream._
import lila.user.{ User => UserModel }

final class Relation(
    env: Env,
    apiC: => Api,
) extends LilaController(env) {

  val api = env.relation.api

  private def getRelations(username: String)(implicit ctx: Context) = {
    val userId = UserModel normalize username
    (ctx.userId ?? { api.fetchRelation(_, userId) }) zip
      (ctx.isAuth ?? { env.pref.api followable userId }) zip
      (ctx.userId ?? { api.fetchBlocks(userId, _) })
  }

  private def renderActions(userId: String, mini: Boolean)(implicit ctx: Context) =
    negotiate(
      html = if (mini) getRelations(userId) map { case ((relation, followable), blocked) =>
        Ok(
          html.relation
            .mini(userId, blocked = blocked, followable = followable, relation = relation),
        )
      }
      else Ok(Json.obj("reload" -> true)).fuccess,
      json = getRelations(userId) map { case ((relation, followable), _) =>
        Ok(
          Json.obj(
            "followable" -> followable,
            "following"  -> relation.contains(true),
            "blocking"   -> relation.contains(false),
          ),
        )
      },
    )

  def follow(userId: String) =
    Auth { implicit ctx => me =>
      api.reachedMaxFollowing(me.id) flatMap {
        case true =>
          env.msg.api
            .postPreset(
              me,
              lila.msg.MsgPreset.maxFollow(me.username, env.relation.maxFollow.value),
            )
            .void
        case _ =>
          env.user.repo
            .enabledById(UserModel normalize userId)
            .flatMap {
              _ ?? { u => api.follow(me.id, u.id) }
            }
            .nevermind >> renderActions(
            userId,
            getBool("mini"),
          )
      }
    }

  def unfollow(userId: String) =
    Auth { implicit ctx => me =>
      api.unfollow(me.id, UserModel normalize userId).nevermind >> renderActions(
        userId,
        getBool("mini"),
      )
    }

  def block(userId: String) =
    Auth { implicit ctx => me =>
      api.block(me.id, UserModel normalize userId).nevermind >> renderActions(
        userId,
        getBool("mini"),
      )
    }

  def unblock(userId: String) =
    Auth { implicit ctx => me =>
      api.unblock(me.id, UserModel normalize userId).nevermind >> renderActions(
        userId,
        getBool("mini"),
      )
    }

  def following(username: String, page: Int) =
    Open { implicit ctx =>
      Reasonable(page, maxPages) {
        OptionFuResult(env.user.repo named username) { user =>
          RelatedPager(api.followingPaginatorAdapter(user.id), page) flatMap { pag =>
            negotiate(
              html = api countFollowers user.id map { nbFollowers =>
                Ok(html.relation.bits.following(user, pag, nbFollowers))
              },
              json = Ok(jsonRelatedPaginator(pag)).fuccess,
            )
          }
        }
      }
    }

  // ndjson whatever is accepted: the app reads it line by line
  def mobileFollowing =
    Auth { implicit ctx => me =>
      onlineFollowing(me, (getInt("nb") | 10) atLeast 1 atMost 50) map { users =>
        Ok(users.map(u => s"${Json stringify u}\n").mkString) as ndJsonContentType
      }
    }

  // everyone followed is read, but there is a limit to that: `relation.limit.follow`
  private[controllers] def onlineFollowing(me: UserModel, nb: Int): Fu[List[JsObject]] =
    api.fetchFollowing(me.id) flatMap { ids =>
      val (playing, others) =
        ids.toList.filter(env.socket.isOnline(_)).sorted partition env.round.playing.apply
      env.user.lightUserApi.asyncMany((playing ::: others) take nb) map {
        _.flatten.map(apiC.statusJson)
      }
    }

  def followers(username: String, page: Int) =
    Open { implicit ctx =>
      Reasonable(page, maxPages) {
        OptionFuResult(env.user.repo named username) { user =>
          RelatedPager(api.followersPaginatorAdapter(user.id), page) flatMap { pag =>
            negotiate(
              html = api countFollowing user.id map { nbFollowing =>
                Ok(html.relation.bits.followers(user, pag, nbFollowing))
              },
              json = Ok(jsonRelatedPaginator(pag)).fuccess,
            )
          }
        }
      }
    }

  def apiFollowing(name: String) = apiRelation(name, Direction.Following)

  def apiFollowers(name: String) = apiRelation(name, Direction.Followers)

  private def apiRelation(name: String, direction: Direction) =
    Action.async { implicit req =>
      env.user.repo.named(name) flatMap {
        _ ?? { user =>
          apiC.jsonStream {
            env.relation.stream
              .follow(user, direction, MaxPerSecond(20))
              .map(env.api.userApi.one)
          }.fuccess
        }
      }
    }

  private def jsonRelatedPaginator(pag: Paginator[Related]) = {
    import lila.user.JsonView.nameWrites
    import lila.relation.JsonView.relatedWrites
    Json.obj("paginator" -> PaginatorJson(pag.mapResults { r =>
      relatedWrites.writes(r) ++ Json
        .obj(
          "perfs" -> r.user.perfs.bestPerfType.map { best =>
            lila.user.JsonView.perfs(r.user, best.some)
          },
        )
        .add("online" -> env.socket.isOnline(r.user.id))
    }))
  }

  def blocks(page: Int) =
    Auth { implicit ctx => me =>
      Reasonable(page, maxPages) {
        RelatedPager(api.blockingPaginatorAdapter(me.id), page) map { pag =>
          html.relation.bits.blocks(me, pag)
        }
      }
    }

  private val maxPages = 20

  private def RelatedPager(adapter: AdapterLike[String], page: Int)(implicit ctx: Context) =
    Paginator(
      adapter = adapter mapFutureList followship,
      currentPage = page,
      maxPerPage = lila.common.config.MaxPerPage(30),
    ).dmap(reasonablePages(_, maxPages))

  private def followship(userIds: Seq[String])(implicit ctx: Context): Fu[List[Related]] =
    env.user.repo usersFromSecondary userIds.map(UserModel.normalize) flatMap { users =>
      (ctx.isAuth ?? { env.pref.api.followableIds(users map (_.id)) }) flatMap { followables =>
        users.map { u =>
          ctx.userId ?? { api.fetchRelation(_, u.id) } map { rel =>
            lila.relation.Related(u, none, followables(u.id), rel)
          }
        }.sequenceFu
      }
    }
}
