package lila.forum

import scala.util.chaining._

import akka.stream.scaladsl._
import org.joda.time.DateTime
import reactivemongo.api.ReadPreference

import lila.common.Bus
import lila.common.paginator._
import lila.db.dsl._
import lila.db.paginator._
import lila.forum.actorApi._
import lila.hub.actorApi.timeline.ForumPost
import lila.hub.actorApi.timeline.Propagate
import lila.i18n.I18nKey
import lila.i18n.{ I18nKeys => trans }
import lila.mod.ModlogApi
import lila.security.{ Granter => MasterGranter }
import lila.user.User
import lila.user.UserContext

final class PostApi(
    env: Env,
    indexer: lila.hub.actors.ForumSearch,
    maxPerPage: lila.common.config.MaxPerPage,
    modLog: ModlogApi,
    spam: lila.security.Spam,
    timeline: lila.hub.actors.Timeline,
    shutup: lila.hub.actors.Shutup,
    detectLanguage: lila.common.DetectLanguage,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    mat: akka.stream.Materializer,
) {

  import BSONHandlers._

  def makePost(
      categ: Categ,
      topic: Topic,
      data: ForumForm.PostData,
  )(implicit ctx: UserContext): Fu[Option[Post]] =
    detectLanguage(data.text) flatMap { lang =>
      env.sequencer(categ.id) {
        // the topic may have been deleted or hidden since it was loaded
        env.topicRepo.coll.byId[Topic](topic.id) flatMap {
          _ ?? { insertPost(categ, _, data, lang.map(_.language)) dmap some }
        }
      }
    }

  private def insertPost(
      categ: Categ,
      topic: Topic,
      data: ForumForm.PostData,
      lang: Option[String],
  )(implicit ctx: UserContext): Fu[Post] =
    env.postRepo.forUser(ctx.me).lastNumber(topic) flatMap { number =>
      recentUserIds(topic, number) flatMap { topicUserIds =>
        val post = Post.make(
          topicId = topic.id,
          author = none,
          userId = ctx.userId,
          ip = ctx.req.remoteAddress.some,
          text = spam.replace(data.text),
          number = number + 1,
          lang = lang,
          troll = ctx.troll,
          hidden = topic.hidden,
          categId = categ.id,
          modIcon = (~data.modIcon && ~ctx.me.map(MasterGranter(_.PublicMod))).option(true),
        )
        env.postRepo findDuplicate post flatMap {
          case Some(dup) if !post.modIcon.getOrElse(false) => fuccess(dup)
          case _ =>
            env.postRepo.coll.insert.one(post) >>
              env.topicRepo.addPost(post) >>
              env.categRepo.addPost(post, newTopic = false) >>-
              (!categ.quiet ?? (indexer ! InsertPost(post))) >>-
              (!categ.quiet ?? env.recent.invalidate()) >>-
              ctx.userId.?? { userId =>
                shutup ! {
                  if (post.isTeam)
                    lila.hub.actorApi.shutup.RecordTeamForumMessage(userId, post.text)
                  else lila.hub.actorApi.shutup.RecordPublicForumMessage(userId, post.text)
                }
              } >>- {
                (ctx.userId ifFalse post.troll ifFalse categ.quiet) ?? { userId =>
                  timeline ! Propagate(ForumPost(userId, topic.id.some, topic.name, post.id))
                    .pipe {
                      _ toFollowersOf userId toUsers topicUserIds exceptUser userId
                    }
                }
                lila.mon.forum.post.create.increment()
                env.mentionNotifier.notifyMentionedUsers(post, topic)
                if (!categ.quiet) Bus.publish(actorApi.CreatePost(post), "forumPost")
              } inject post
        }
      }
    }

  // Left: why the edit is refused
  def editPost(topic: Topic, post: Post, newText: String, user: User): Fu[Either[I18nKey, Post]] =
    if (!post.canBeEditedBy(user.id))
      fuccess(Left(trans.notAuthorizedToEditPost))
    else if (topic.closed && !MasterGranter(_.ModerateForum)(user))
      fuccess(Left(trans.thisTopicIsNowClosed))
    else if (!post.canStillBeEdited || post.shadowbannedSince(user))
      fuccess(Left(trans.postCannotBeEdited))
    else {
      val edited  = post.editPost(DateTime.now, spam replace newText)
      val changed = edited.text != post.text
      for {
        lang  <- changed ?? detectLanguage.ifAvailable(newText)
        categ <- changed ?? env.categRepo.bySlug(topic.categId)
        newPost = edited.copy(lang = lang.map(_.language) orElse post.lang)
        _ <- env.postRepo.coll.update.one(
          $id(post.id),
          $set(
            "text"        -> newPost.text,
            "editHistory" -> newPost.editHistory,
            "updatedAt"   -> newPost.updatedAt,
            "lang"        -> newPost.lang,
          ),
        )
      } yield {
        if (changed) {
          if (!categ.exists(_.quiet)) {
            indexer ! InsertPost(newPost)
            env.recent.invalidate()
          }
          shutup ! {
            if (newPost.isTeam)
              lila.hub.actorApi.shutup.RecordTeamForumMessage(user.id, newPost.text)
            else lila.hub.actorApi.shutup.RecordPublicForumMessage(user.id, newPost.text)
          }
        }
        Right(newPost)
      }
    }

  def urlData(postId: String, forUser: Option[User]): Fu[Option[PostUrlData]] =
    get(postId) flatMap {
      case Some((_, post)) if !post.visibleBy(forUser) => fuccess(none[PostUrlData])
      case Some((topic, post)) =>
        pageOf(post, forUser) dmap { page =>
          PostUrlData(topic.categId, topic.slug, page, post.number).some
        }
      case _ => fuccess(none)
    }

  def pageOf(post: Post, forUser: Option[User]): Fu[Int] =
    env.postRepo.forUser(forUser).countBefore(post.topicId, post.createdAt) dmap {
      _ / maxPerPage.value + 1
    }

  def get(postId: String): Fu[Option[(Topic, Post)]] =
    env.postRepo.coll.byId[Post](postId) flatMap {
      _ ?? { post =>
        env.topicRepo.coll.byId[Topic](post.topicId) dmap2 { _ -> post }
      }
    }

  def react(post: Post, me: User, reaction: String, v: Boolean): Fu[Option[Post]] =
    (Post.reactions(reaction) && !post.erased && post.visibleBy(me)) ?? {
      // shadowbanned: don't record the reaction, others would see it
      if (v && me.marks.troll) fuccess(post.some)
      else {
        if (v) lila.mon.forum.reaction(reaction).increment()
        env.postRepo.coll
          .findAndUpdateEasy[Post](
            selector = $id(post.id),
            update = {
              if (v) $addToSet(s"reactions.$reaction" -> me.id)
              else $pull(s"reactions.$reaction"       -> me.id)
            },
            fetchNewObject = true,
          )
      }
    }

  def views(posts: List[Post]): Fu[List[PostView]] =
    for {
      topics <- env.topicRepo.coll.byIds[Topic](posts.map(_.topicId).distinct)
      categs <- env.categRepo.coll.byIds[Categ](topics.map(_.categId).distinct)
    } yield posts map { post =>
      for {
        topic <- topics find (_.id == post.topicId)
        categ <- categs find (_.slug == topic.categId)
      } yield PostView(post, topic, categ, lastPageOf(topic, none))
    } flatten

  def viewsFromIds(postIds: Seq[Post.ID]): Fu[List[PostView]] =
    env.postRepo.coll.byOrderedIds[Post, Post.ID](postIds)(_.id) flatMap views

  def viewOf(post: Post): Fu[Option[PostView]] =
    views(List(post)) dmap (_.headOption)

  def liteViews(posts: Seq[Post]): Fu[Seq[PostLiteView]] =
    env.topicRepo.coll.byIds[Topic](posts.map(_.topicId).distinct) map { topics =>
      posts flatMap { post =>
        topics.find(_.id == post.topicId) map { PostLiteView(post, _) }
      }
    }
  def liteViewsByIds(postIds: Seq[Post.ID]): Fu[Seq[PostLiteView]] =
    env.postRepo.coll
      .find($inIds(postIds), $doc("editHistory" -> false, "ip" -> false).some)
      .cursor[Post](ReadPreference.secondaryPreferred)
      .list(postIds.size)
      .flatMap(liteViews)

  def liteView(post: Post): Fu[Option[PostLiteView]] =
    liteViews(List(post)) dmap (_.headOption)

  def miniPosts(posts: List[Post]): Fu[List[MiniForumPost]] =
    env.topicRepo.coll.byIds[Topic](posts.map(_.topicId).distinct) map { topics =>
      posts flatMap { post =>
        topics find (_.id == post.topicId) map { topic =>
          MiniForumPost(
            isTeam = post.isTeam,
            postId = post.id,
            topicName = topic.name,
            userId = post.userId,
            text = post.text take 200,
            createdAt = post.createdAt,
          )
        }
      }
    }

  def lastPageOf(topic: Topic, forUser: Option[User]): Int =
    (topic.nbPosts(forUser) + maxPerPage.value - 1) / maxPerPage.value

  def paginator(topic: Topic, page: Int, me: Option[User]): Fu[Paginator[Post]] =
    Paginator(
      new Adapter(
        collection = env.postRepo.coll,
        selector = env.postRepo.forUser(me) selectTopic topic.id,
        projection = none,
        sort = env.postRepo.sortQuery,
      ),
      currentPage = page,
      maxPerPage = maxPerPage,
    )

  def deleteAllByUser(user: User, mod: User): Funit =
    env.postRepo.unsafe
      .allByUserCursor(user)
      .documentSource()
      .mapAsyncUnordered(2) { post =>
        viewOf(post).flatMap(_ ?? { view => deletePostView(view, mod) })
      }
      .runWith(Sink.ignore)
      .void

  def delete(categSlug: String, postId: String, mod: User): Fu[Boolean] =
    env.postRepo.unsafe.byCategAndId(categSlug, postId) flatMap {
      _ ?? { post =>
        viewOf(post) flatMap {
          _ ?? { view =>
            deletePostView(view, mod)
          }
        }
      }
    }

  def deletePostView(view: PostView, mod: User): Fu[Boolean] =
    (for {
      first <- env.sequencer(view.categ.id) {
        env.postRepo.unsafe.isFirstPost(view.topic.id, view.post.id) flatMap { first =>
          (if (first) env.topicApi.delete(view.categ, view.topic)
           else
             env.postRepo.coll.delete.one($id(view.post.id)) >>
               (env.topicApi denormalize view.topic) >>
               (env.categApi denormalize view.categ) >>-
               env.recent.invalidate() >>-
               (indexer ! RemovePost(view.post.id))) inject first
        }
      }
      _ <- MasterGranter(_.ModerateForum)(mod) ?? modLog
        .deletePost(
          mod.id,
          view.post.userId,
          view.post.author,
          text = "%s / %s / %s".format(view.categ.name, view.topic.name, view.post.text),
        )
    } yield first)

  def allUserIds(topicId: Topic.ID, forUser: Option[User]) =
    env.postRepo.forUser(forUser) allUserIdsByTopicId topicId

  def nbByUser(userId: String) = env.postRepo.coll.countSel($doc("userId" -> userId))

  private def recentUserIds(topic: Topic, newPostNumber: Int) =
    env.postRepo.coll
      .distinctEasy[User.ID, List](
        "userId",
        $doc(
          "topicId" -> topic.id,
          "number" $gt (newPostNumber - 10),
          "createdAt" $gt DateTime.now.minusDays(5),
        ),
        ReadPreference.secondaryPreferred,
      )

  def erase(user: User): Funit =
    for {
      postIds <- env.postRepo.idsByUser(user.id)
      _       <- env.topicRepo.eraseUser(user.id)
      _ <- env.postRepo.coll.update
        .one(
          $doc("userId" -> user.id),
          $unset("userId", "editHistory", "lang", "ip") ++
            $set("text" -> "", "erasedAt" -> DateTime.now),
          multi = true,
        )
    } yield {
      env.recent.invalidate()
      postIds.grouped(500).foreach(ids => indexer ! RemovePosts(ids))
    }
}
