package controllers

import scala.concurrent.duration._

import play.api.libs.json._
import views._

import lila.api.Context
import lila.app._
import lila.common.HTTPRequest
import lila.common.IpAddress

final class ForumTopic(env: Env) extends LilaController(env) with ForumController {

  private val CreateRateLimit =
    new lila.memo.RateLimit[IpAddress](2, 5.minutes, key = "forum.topic")

  private def noUserTopics(implicit ctx: Context) =
    refused(Forbidden, lila.i18n.I18nKeys.cannotPostToCategory)

  def form(categSlug: String) =
    Auth { implicit ctx => _ =>
      NotForKids {
        OptionFuResult(env.forum.categRepo bySlug categSlug) { categ =>
          if (categ.isArticles) noUserTopics
          else
            CategGrantWrite(categSlug) {
              forms.anyCaptcha map { captcha =>
                Ok(html.forum.topic.form(categ, forms.topic, captcha))
              }
            }
        }
      }
    }

  def create(categSlug: String) =
    AuthBody { implicit ctx => me =>
      CategGrantWrite(categSlug) {
        implicit val req = ctx.body
        OptionFuResult(env.forum.categRepo bySlug categSlug) { categ =>
          if (categ.isArticles) noUserTopics
          else
            forms.topic
              .bindFromRequest()
              .fold(
                err =>
                  negotiate(
                    html = forms.anyCaptcha map { captcha =>
                      BadRequest(html.forum.topic.form(categ, err, captcha))
                    },
                    json = postFormError(err),
                  ),
                data =>
                  CreateRateLimit(HTTPRequest lastRemoteAddress ctx.req) {
                    topicApi.makeTopic(categ, data, me) flatMap { topic =>
                      negotiate(
                        html = Redirect(routes.ForumTopic.show(categ.slug, topic.slug, 1)).fuccess,
                        json = JsonOk(
                          Json.obj("categ" -> categ.slug, "topic" -> topic.slug),
                        ).fuccess,
                      )
                    }
                  }(tooManyPosts),
              )
        }
      }
    }

  def show(categSlug: String, slug: String, page: Int) =
    Open { implicit ctx =>
      NotForKids {
        OptionFuResult(topicApi.show(categSlug, slug, page, ctx.me)) { case (categ, topic, posts) =>
          isGrantedWrite(categSlug) flatMap { canWrite =>
            negotiate(
              html =
                for {
                  unsub <- ctx.userId ?? env.timeline.status(s"forum:${topic.id}")
                  form <-
                    (!posts.hasNextPage && canWrite && topic.open && !topic.isOld) ??
                      forms.postWithCaptcha.map(_.some)
                  canModCateg <- isGrantedMod(categ.slug)
                  _ <- env.user.lightUserApi preloadMany posts.currentPageResults.flatMap(_.userId)
                } yield Ok(
                  html.forum.topic.show(categ, topic, posts, form, unsub, canModCateg = canModCateg),
                ),
              json = for {
                canReact <- isGrantedReact(categSlug)
                json     <- jsonView.topic(categ, topic, posts, canWrite, canReact, ctx.me)
              } yield JsonOk(json),
            )
          }
        }
      }
    }

  def close(categSlug: String, slug: String) =
    Auth { implicit ctx => me =>
      CategGrantMod(categSlug) {
        OptionFuRedirect(topicApi.show(categSlug, slug, 1, ctx.me)) { case (categ, topic, pag) =>
          topicApi.toggleClose(categ, topic, me) inject
            routes.ForumTopic.show(categSlug, slug, pag.nbPages)
        }
      }
    }

  def hide(categSlug: String, slug: String) =
    Secure(_.ModerateForum) { implicit ctx => me =>
      OptionFuRedirect(topicApi.show(categSlug, slug, 1, ctx.me)) { case (categ, topic, pag) =>
        topicApi.toggleHide(categ, topic, me) inject
          routes.ForumTopic.show(categSlug, slug, pag.nbPages)
      }
    }

  def sticky(categSlug: String, slug: String) =
    Auth { implicit ctx => me =>
      CategGrantMod(categSlug) {
        OptionFuRedirect(topicApi.show(categSlug, slug, 1, ctx.me)) { case (categ, topic, pag) =>
          topicApi.toggleSticky(categ, topic, me) inject
            routes.ForumTopic.show(categSlug, slug, pag.nbPages)
        }
      }
    }

  /** Returns a list of the usernames of people participating in a forum topic conversation
    */
  def participants(topicId: String) =
    Auth { _ => me =>
      for {
        userIds   <- postApi.allUserIds(topicId, me.some)
        usernames <- env.user.repo usernamesByIds userIds
      } yield Ok(Json.toJson(usernames.sortBy(_.toLowerCase)))
    }
}
