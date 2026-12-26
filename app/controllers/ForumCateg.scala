package controllers

import views._

import lila.app._

final class ForumCateg(env: Env) extends LilaController(env) with ForumController {

  def index =
    Open { implicit ctx =>
      pageHit
      NotForKids {
        for {
          teamIds <- ctx.userId ?? teamCache.teamIdsList
          categs  <- categApi.list(teamIds, ctx.me)
          res <- negotiate(
            html = env.user.lightUserApi.preloadMany(categs.flatMap(_.lastPostUserId)) inject
              Ok(html.forum.categ.index(categs)),
            json = jsonView.index(categs) dmap { JsonOk(_) },
          )
        } yield res
      }
    }

  def show(slug: String, page: Int) =
    Open { implicit ctx =>
      NotForKids {
        OptionFuResult(categApi.show(slug, page, ctx.me)) { case (categ, topics) =>
          for {
            canWrite    <- isGrantedWrite(categ.slug)
            stickyPosts <- (page == 1) ?? env.forum.topicApi.getSticky(categ, ctx.me)
            res <- negotiate(
              html = env.user.lightUserApi.preloadMany(
                topics.currentPageResults.flatMap(_.lastPostUserId),
              ) inject Ok(html.forum.categ.show(categ, topics, canWrite, stickyPosts)),
              json = jsonView.categ(categ, topics, stickyPosts, canWrite) dmap { JsonOk(_) },
            )
          } yield res
        }
      }
    }
}
