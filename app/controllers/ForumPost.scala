package controllers

import scala.concurrent.duration._

import play.api.libs.json.Json
import views._

import lila.app._
import lila.common.HTTPRequest
import lila.common.IpAddress

final class ForumPost(env: Env) extends LilaController(env) with ForumController {

  private val CreateRateLimit =
    new lila.memo.RateLimit[IpAddress](4, 5.minutes, key = "forum.post")

  private val SearchRateLimitPerIP = new lila.memo.RateLimit[IpAddress](
    credits = 50,
    duration = 5.minutes,
    key = "search.forum.ip",
    enforce = env.net.rateLimit.value,
  )

  def search(text: String, page: Int) =
    OpenBody { implicit ctx =>
      NotForKids {
        if (text.trim.isEmpty) Redirect(routes.ForumCateg.index).fuccess
        else
          SearchRateLimitPerIP(HTTPRequest lastRemoteAddress ctx.req) {
            for {
              teamIds <- ctx.userId ?? env.team.cached.teamIdsSet
              posts   <- env.forumSearch(text, page, ctx.troll)
              // the search of a troll user also finds the posts of other troll users
              visible = posts.withCurrentPageResults(
                posts.currentPageResults.filter(_.post visibleBy ctx.me),
              )
            } yield Ok(html.forum.search(text, visible, teamIds))
          }(rateLimitedFu)
      }
    }

  def create(categSlug: String, slug: String, page: Int) =
    OpenBody { implicit ctx =>
      CategGrantWrite(categSlug) {
        implicit val req = ctx.body
        OptionFuResult(topicApi.show(categSlug, slug, page, ctx.me)) { case (categ, topic, posts) =>
          if (topic.closed) fuccess(BadRequest("This topic is closed"))
          else if (topic.isOld) fuccess(BadRequest("This topic is archived"))
          else
            forms.post
              .bindFromRequest()
              .fold(
                err =>
                  for {
                    captcha     <- forms.anyCaptcha
                    unsub       <- ctx.userId ?? env.timeline.status(s"forum:${topic.id}")
                    canModCateg <- isGrantedMod(categ.slug)
                  } yield BadRequest(
                    html.forum.topic
                      .show(
                        categ,
                        topic,
                        posts,
                        Some(err -> captcha),
                        unsub,
                        canModCateg = canModCateg,
                      ),
                  ),
                data =>
                  CreateRateLimit(HTTPRequest lastRemoteAddress ctx.req) {
                    postApi.makePost(categ, topic, data) flatMap {
                      case Some(post) => Redirect(routes.ForumPost.redirect(post.id)).fuccess
                      case None       => notFound
                    }
                  }(rateLimitedFu),
              )
        }
      }
    }

  def edit(postId: String) =
    AuthBody { implicit ctx => me =>
      implicit val req = ctx.body
      val form         = forms.postEdit.bindFromRequest()
      // give the text back, so that it isn't lost
      def refused(status: Status, reason: String) =
        status(s"$reason\n\nYour edit was not saved:\n\n${~form.data.get("changes")}")
      form.fold(
        _ =>
          refused(
            BadRequest,
            s"A post must have between 3 and ${lila.forum.ForumForm.maxTextLength} characters.",
          ).fuccess,
        data =>
          CreateRateLimit(HTTPRequest lastRemoteAddress ctx.req) {
            postApi.get(postId) flatMap {
              case None => refused(NotFound, "Post no longer exists.").fuccess
              case Some((topic, post)) =>
                isGrantedWrite(topic.categId) flatMap {
                  case false =>
                    refused(Forbidden, "You cannot post to this category").fuccess
                  case true =>
                    postApi.editPost(topic, post, data.changes, me) map {
                      case Left(reason)   => refused(BadRequest, reason)
                      case Right(newPost) => Redirect(routes.ForumPost.redirect(newPost.id))
                    }
                }
            }
          }(refused(TooManyRequests, "Too many requests. Try again later.").fuccess),
      )
    }

  def delete(categSlug: String, id: String) =
    Auth { implicit ctx => me =>
      CategGrantMod(categSlug) {
        postApi.delete(categSlug, id, me) map { topicDeleted =>
          Ok(
            if (topicDeleted) Json.obj("redirect" -> routes.ForumCateg.show(categSlug).url)
            else Json.obj(),
          )
        }
      }
    }

  def react(id: String, reaction: String, v: Boolean) =
    Auth { implicit ctx => me =>
      OptionFuResult(postApi.get(id)) { case (topic, post) =>
        isGrantedReact(topic.categId) flatMap {
          _ ?? postApi.react(post, me, reaction, v)
        } map {
          _ ?? { newPost =>
            Ok(views.html.forum.post.reactions(newPost, canReact = true))
          }
        }
      }
    }

  def redirect(id: String) =
    Open { implicit ctx =>
      OptionResult(postApi.urlData(id, ctx.me)) {
        case lila.forum.PostUrlData(categ, topic, page, number) =>
          Redirect(routes.ForumTopic.show(categ, topic, page).url + "#" + number)
      }
    }
}
