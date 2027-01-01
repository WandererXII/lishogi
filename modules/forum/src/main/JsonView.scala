package lila.forum

import play.api.i18n.Lang
import play.api.libs.json._

import lila.common.Json.instantWrites
import lila.common.paginator.Paginator
import lila.common.paginator.PaginatorJson
import lila.security.{ Granter => MasterGranter }
import lila.user.User

final class JsonView(
    lightUserApi: lila.user.LightUserApi,
    postApi: PostApi,
)(implicit ec: scala.concurrent.ExecutionContext) {

  def index(categs: List[CategView])(implicit lang: Lang): Fu[JsObject] =
    lightUserApi.preloadMany(categs.flatMap(_.lastPostUserId)) inject Json.obj(
      "categs" -> categs.map { view =>
        categJson(view.categ) ++ Json
          .obj(
            "nbTopics" -> view.nbTopics,
            "nbPosts"  -> view.nbPosts,
          )
          .add("lastPost" -> view.lastPost.map { case (topic, post, page) =>
            lastPostJson(post, page) ++ Json.obj(
              "topicSlug" -> topic.slug,
              "topicName" -> topic.name,
            )
          })
      },
    )

  def categ(
      categ: Categ,
      topics: Paginator[TopicView],
      sticky: List[TopicView],
      canWrite: Boolean,
  )(implicit lang: Lang): Fu[JsObject] =
    lightUserApi.preloadMany(
      (sticky ++ topics.currentPageResults).flatMap(_.lastPostUserId),
    ) inject Json.obj(
      "categ"    -> categJson(categ),
      "canWrite" -> (canWrite && !categ.isArticles),
      "sticky"   -> sticky.map(topicViewJson),
      "topics"   -> PaginatorJson(topics mapResults topicViewJson),
    )

  def topic(
      categ: Categ,
      topic: Topic,
      posts: Paginator[Post],
      canWrite: Boolean,
      canReact: Boolean,
      me: Option[User],
  )(implicit lang: Lang): Fu[JsObject] =
    lightUserApi.preloadMany(posts.currentPageResults.flatMap(_.userId)) inject Json.obj(
      "categ" -> categJson(categ),
      "topic" -> topicJson(topic, nbReplies = posts.nbResults - 1)
        .add("archived" -> topic.isOld)
        .add("opId" -> topic.userId),
      "posts"    -> PaginatorJson(posts mapResults { postJson(topic, _, me) }),
      "canWrite" -> canWrite,
      "canReact" -> canReact,
    )

  def search(posts: Paginator[PostView], me: Option[User])(implicit lang: Lang): Fu[JsObject] =
    lightUserApi.preloadMany(posts.currentPageResults.flatMap(_.post.userId)) >>
      posts.mapFutureResults { view =>
        postApi.pageOf(view.post, me) dmap { page =>
          Json.obj(
            "post"  -> postJson(view.topic, view.post, me),
            "categ" -> Json.obj("slug" -> view.categ.slug, "name" -> view.categ.translatedName),
            "topic" -> Json.obj("slug" -> view.topic.slug, "name" -> view.topic.name),
            "page"  -> page,
          )
        }
      } dmap { pager => Json.obj("posts" -> PaginatorJson(pager)) }

  def post(topic: Topic, post: Post, me: Option[User]): Fu[JsObject] =
    lightUserApi.preloadMany(post.userId.toList) inject
      Json.obj("post" -> postJson(topic, post, me))

  def newPost(topic: Topic, p: Post, me: Option[User]): Fu[JsObject] =
    post(topic, p, me) zip postApi.pageOf(p, me) dmap { case (json, page) =>
      json + ("page" -> JsNumber(page))
    }

  def reactions(post: Post): JsObject =
    JsObject((~post.reactions).collect {
      case (reaction, users) if users.nonEmpty => reaction -> Json.toJson(users)
    })

  def urlData(data: PostUrlData): JsObject =
    Json.obj(
      "categ"  -> data.categ,
      "topic"  -> data.topic,
      "page"   -> data.page,
      "number" -> data.number,
    )

  private def categJson(categ: Categ)(implicit lang: Lang) =
    Json
      .obj(
        "slug" -> categ.slug,
        "name" -> categ.translatedName,
        "desc" -> categ.desc,
      )
      .add("team" -> categ.team)

  private def topicJson(topic: Topic, nbReplies: Int) =
    Json
      .obj(
        "id"        -> topic.id,
        "slug"      -> topic.slug,
        "name"      -> topic.name,
        "nbReplies" -> nbReplies,
      )
      .add("closed" -> topic.closed)
      .add("sticky" -> topic.isSticky)

  private def topicViewJson(view: TopicView) =
    topicJson(view.topic, view.nbReplies)
      .add("lastPost" -> view.lastPost.map { lastPostJson(_, view.lastPage) })

  private def lastPostJson(post: Post, page: Int) =
    Json
      .obj(
        "id"        -> post.id,
        "number"    -> post.number,
        "page"      -> page,
        "createdAt" -> post.createdAt,
      )
      .add("user" -> userJson(post))

  private def postJson(topic: Topic, post: Post, me: Option[User]) = {
    val user = userJson(post)
    val canEdit = me.exists { u =>
      (topic.open || MasterGranter(_.ModerateForum)(u)) && post.shouldShowEditForm(u)
    }
    Json
      .obj(
        "id"        -> post.id,
        "number"    -> post.number,
        "text"      -> (if (post.erased) "" else post.text),
        "createdAt" -> post.createdAt,
      )
      .add("user" -> user)
      .add("author" -> user.isEmpty.option(post.showAuthor))
      .add("updatedAt" -> post.updatedAt)
      .add("erased" -> post.erased)
      .add("modIcon" -> ~post.modIcon)
      .add("canEdit" -> canEdit)
      .add("reactions" -> post.reactions.map(_ => reactions(post)).filter(_.fields.nonEmpty))
  }

  private def userJson(post: Post) =
    post.userId.ifFalse(post.erased) map lightUserApi.syncFallback
}
