package controllers

import scala.concurrent.duration._

import play.api.libs.json.Json
import views._

import lila.app._
import lila.common.HTTPRequest
import lila.common.IpAddress
import lila.common.paginator.Paginator
import lila.i18n.{ I18nKeys => trans }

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
        if (text.trim.isEmpty)
          negotiate(
            html = Redirect(routes.ForumCateg.index).fuccess,
            json = jsonView.search(Paginator.empty, ctx.me) dmap { JsonOk(_) },
          )
        else
          SearchRateLimitPerIP(HTTPRequest lastRemoteAddress ctx.req) {
            for {
              posts <- env.forumSearch(text, page, ctx.troll)
              // the search of a troll user also finds the posts of other troll users
              visible = posts.withCurrentPageResults(
                posts.currentPageResults.filter(_.post visibleBy ctx.me),
              )
              res <- negotiate(
                html = Ok(html.forum.search(text, visible)).fuccess,
                json = jsonView.search(visible, ctx.me) dmap { JsonOk(_) },
              )
            } yield res
          }(tooManyPosts)
      }
    }

  def create(categSlug: String, slug: String, page: Int) =
    OpenBody { implicit ctx =>
      CategGrantWrite(categSlug) {
        implicit val req = ctx.body
        OptionFuResult(topicApi.show(categSlug, slug, page, ctx.me)) { case (categ, topic, posts) =>
          if (topic.closed) refused(BadRequest, trans.thisTopicIsNowClosed)
          else if (topic.isOld) refused(BadRequest, trans.thisTopicIsArchived)
          else
            forms.post
              .bindFromRequest()
              .fold(
                err =>
                  negotiate(
                    html =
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
                    json = postFormError(err),
                  ),
                data =>
                  CreateRateLimit(HTTPRequest lastRemoteAddress ctx.req) {
                    postApi.makePost(categ, topic, data) flatMap {
                      case Some(post) =>
                        negotiate(
                          html = Redirect(routes.ForumPost.redirect(post.id)).fuccess,
                          json = jsonView.newPost(topic, post, ctx.me) dmap { JsonOk(_) },
                        )
                      case None => notFound
                    }
                  }(tooManyPosts),
              )
        }
      }
    }

  def edit(postId: String) =
    AuthBody { implicit ctx => me =>
      implicit val req = ctx.body
      val form         = forms.postEdit.bindFromRequest()
      // give the text back, so that it isn't lost
      def notSaved(status: Status, reason: String) =
        negotiate(
          html = status(
            s"$reason\n\n${trans.editWasNotSaved.txt()}\n\n${~form.data.get("changes")}",
          ).fuccess,
          json = status(jsonError(reason)).fuccess,
        )
      form.fold(
        _ => notSaved(BadRequest, textLengthError),
        data =>
          CreateRateLimit(HTTPRequest lastRemoteAddress ctx.req) {
            postApi.get(postId) flatMap {
              case None => notSaved(NotFound, trans.postNoLongerExists.txt())
              case Some((topic, post)) =>
                isGrantedWrite(topic.categId) flatMap {
                  case false => notSaved(Forbidden, trans.cannotPostToCategory.txt())
                  case true =>
                    postApi.editPost(topic, post, data.changes, me) flatMap {
                      case Left(reason) => notSaved(BadRequest, reason.txt())
                      case Right(newPost) =>
                        negotiate(
                          html = Redirect(routes.ForumPost.redirect(newPost.id)).fuccess,
                          json = jsonView.post(topic, newPost, me.some) dmap { JsonOk(_) },
                        )
                    }
                }
            }
          }(notSaved(TooManyRequests, trans.tooManyRequests.txt())),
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
        isGrantedReact(topic.categId) flatMap { granted =>
          granted ?? postApi.react(post, me, reaction, v) flatMap { newPost =>
            negotiate(
              html = fuccess {
                newPost ?? { p => Ok(views.html.forum.post.reactions(p, canReact = true)) }
              },
              json = newPost match {
                case Some(p) => JsonOk(Json.obj("reactions" -> jsonView.reactions(p))).fuccess
                case None if granted => notFoundJson()
                case None            => refused(Forbidden, trans.cannotPostToCategory)
              },
            )
          }
        }
      }
    }

  def redirect(id: String) =
    Open { implicit ctx =>
      OptionFuResult(postApi.urlData(id, ctx.me)) {
        case data @ lila.forum.PostUrlData(categ, topic, page, number) =>
          negotiate(
            html = Redirect(routes.ForumTopic.show(categ, topic, page).url + "#" + number).fuccess,
            json = JsonOk(jsonView.urlData(data)).fuccess,
          )
      }
    }
}
