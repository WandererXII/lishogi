package lila.forum

import lila.common.Bus
import lila.common.String.noShouting
import lila.common.paginator._
import lila.db.dsl._
import lila.db.paginator._
import lila.forum.actorApi._
import lila.hub.actorApi.timeline.ForumPost
import lila.hub.actorApi.timeline.Propagate
import lila.security.{ Granter => MasterGranter }
import lila.user.User
import lila.user.UserContext

final private[forum] class TopicApi(
    env: Env,
    indexer: lila.hub.actors.ForumSearch,
    maxPerPage: lila.common.config.MaxPerPage,
    modLog: lila.mod.ModlogApi,
    spam: lila.security.Spam,
    timeline: lila.hub.actors.Timeline,
    shutup: lila.hub.actors.Shutup,
    detectLanguage: lila.common.DetectLanguage,
)(implicit ec: scala.concurrent.ExecutionContext) {

  import BSONHandlers._

  def show(
      categSlug: String,
      slug: String,
      page: Int,
      forUser: Option[User],
  ): Fu[Option[(Categ, Topic, Paginator[Post])]] =
    for {
      data <- env.categRepo bySlug categSlug flatMap {
        _ ?? { categ =>
          env.topicRepo.forUser(forUser).byTree(categSlug, slug) dmap {
            _ map (categ -> _)
          }
        }
      }
      res <- data ?? { case (categ, topic) =>
        lila.mon.forum.topic.view.increment()
        env.postApi.paginator(topic, page, forUser) map { (categ, topic, _).some }
      }
    } yield res

  def makeTopic(
      categ: Categ,
      data: ForumForm.TopicData,
      me: User,
  )(implicit ctx: UserContext): Fu[Topic] =
    env.topicRepo.nextSlug(categ, data.name) zip detectLanguage(data.post.text) flatMap {
      case (slug, lang) =>
        val topic = Topic.make(
          categId = categ.slug,
          slug = slug,
          name = noShouting(data.name),
          userId = me.id,
          troll = me.marks.troll,
          hidden = categ.quiet || data.looksLikeVenting,
        )
        val post = Post.make(
          topicId = topic.id,
          author = none,
          userId = ctx.me map (_.id),
          ip = ctx.req.remoteAddress.some,
          troll = ctx.troll,
          hidden = topic.hidden,
          text = spam.replace(data.post.text),
          lang = lang map (_.language),
          number = 1,
          categId = categ.id,
          modIcon = (~data.post.modIcon && ~ctx.me.map(MasterGranter(_.PublicMod))).option(true),
        )
        insertTopic(topic, post) >>-
          (!categ.quiet ?? (indexer ! InsertPost(post))) >>-
          (!categ.quiet ?? env.recent.invalidate()) >>-
          ctx.userId.?? { userId =>
            val text = s"${topic.name} ${post.text}"
            shutup ! {
              if (post.isTeam) lila.hub.actorApi.shutup.RecordTeamForumMessage(userId, text)
              else lila.hub.actorApi.shutup.RecordPublicForumMessage(userId, text)
            }
          } >>- {
            (ctx.userId ifFalse post.troll ifFalse categ.quiet) ?? { userId =>
              timeline ! Propagate(ForumPost(userId, topic.id.some, topic.name, post.id))
                .toFollowersOf(userId)
            }
            lila.mon.forum.post.create.increment().unit
          } >>- {
            env.mentionNotifier.notifyMentionedUsers(post, topic)
            if (!categ.quiet) Bus.publish(actorApi.CreatePost(post), "forumPost")
          } inject topic
    }

  def makeArticleDiscuss(categ: Categ, slug: String, name: String, url: String): Funit =
    env.topicRepo.unsafe.byTree(categ.slug, slug) flatMap {
      _.isEmpty ?? {
        val topic = Topic.make(
          categId = categ.slug,
          slug = slug,
          name = name,
          troll = false,
          userId = User.lishogiId,
          hidden = false,
        )
        val post = Post.make(
          topicId = topic.id,
          author = none,
          userId = User.lishogiId.some,
          ip = none,
          troll = false,
          hidden = false,
          text = s"Comments on $url",
          lang = none,
          number = 1,
          categId = categ.id,
          modIcon = true.some,
        )
        insertTopic(topic, post) >>-
          (indexer ! InsertPost(post)) >>-
          env.recent.invalidate() >>-
          Bus.publish(actorApi.CreatePost(post), "forumPost")
      }
    }

  private def insertTopic(topic: Topic, post: Post): Funit =
    env.sequencer(topic.categId) {
      env.postRepo.coll.insert.one(post) >>
        env.topicRepo.coll.insert.one(topic withPost post) >>
        env.categRepo.addPost(post, newTopic = true)
    }

  def paginator(categ: Categ, page: Int, forUser: Option[User]): Fu[Paginator[TopicView]] = {
    val adapter = new Adapter[Topic](
      collection = env.topicRepo.coll,
      selector = env.topicRepo.forUser(forUser) byCategNotStickyQuery categ,
      projection = none,
      sort =
        if (forUser.exists(_.marks.troll)) $sort desc "updatedAtTroll"
        else $sort.updatedDesc,
    ) mapFutureList {
      _.map(withVisibleCounts(_, forUser)).sequenceFu flatMap { topics =>
        env.postRepo.coll.optionsByOrderedIds[Post, String](topics.map(_ lastPostId forUser))(
          _.id,
        ) map { posts =>
          topics zip posts map { case (topic, post) =>
            TopicView(categ, topic, post, env.postApi.lastPageOf(topic, forUser), forUser)
          }
        }
      }
    }
    Paginator(
      adapter = adapter,
      currentPage = page,
      maxPerPage = maxPerPage,
    )
  }

  def getSticky(categ: Categ, forUser: Option[User]): Fu[List[TopicView]] =
    env.topicRepo.stickyByCateg(categ) flatMap { topics =>
      topics.map {
        withVisibleCounts(_, forUser) flatMap { topic =>
          env.postRepo.coll.byId[Post](topic lastPostId forUser) map { post =>
            TopicView(categ, topic, post, env.postApi.lastPageOf(topic, forUser), forUser)
          }
        }
      }.sequenceFu
    }

  // the stored troll fields include the posts of all troll users,
  // but a troll user only sees their own
  def withVisibleCounts(topic: Topic, forUser: Option[User]): Fu[Topic] =
    if (forUser.exists(_.marks.troll)) {
      val postRepo = env.postRepo forUser forUser
      postRepo.countByTopic(topic) zip postRepo.lastByTopic(topic) dmap {
        case (nbPosts, lastPost) =>
          topic.copy(nbPostsTroll = nbPosts, lastPostIdTroll = lastPost.??(_.id))
      }
    } else fuccess(topic)

  // run in env.sequencer
  def delete(categ: Categ, topic: Topic): Funit =
    env.postRepo.idsByTopicId(topic.id) flatMap { postIds =>
      (env.postRepo.unsafe removeByTopic topic.id zip env.topicRepo.coll.delete
        .one($id(topic.id))) >>
        (env.categApi denormalize categ) >>-
        (indexer ! RemovePosts(postIds)) >>-
        env.recent.invalidate()
    }

  def toggleClose(categ: Categ, topic: Topic, mod: User): Funit =
    env.topicRepo.close(topic.id, topic.open) >> {
      MasterGranter(_.ModerateForum)(mod) ??
        modLog.toggleCloseTopic(mod.id, categ.name, topic.name, topic.open)
    }

  def toggleHide(categ: Categ, topic: Topic, mod: User): Funit =
    env.topicRepo.hide(topic.id, topic.visibleOnHome) >> {
      MasterGranter(_.ModerateForum)(mod) ?? {
        env.postRepo.hideByTopic(topic.id, topic.visibleOnHome) >>
          modLog.toggleHideTopic(mod.id, categ.name, topic.name, topic.visibleOnHome)
      } >>- env.recent.invalidate()
    }

  def toggleSticky(categ: Categ, topic: Topic, mod: User): Funit =
    env.topicRepo.sticky(topic.id, !topic.isSticky) >> {
      MasterGranter(_.ModerateForum)(mod) ??
        modLog.toggleStickyTopic(mod.id, categ.name, topic.name, !topic.isSticky)
    }

  // run in env.sequencer, or it can overwrite newer counts
  def denormalize(topic: Topic): Funit =
    for {
      nbPosts       <- env.postRepo countByTopic topic
      lastPost      <- env.postRepo lastByTopic topic
      nbPostsTroll  <- env.postRepo.unsafe countByTopic topic
      lastPostTroll <- env.postRepo.unsafe lastByTopic topic
      _ <-
        env.topicRepo.coll.update
          .one(
            $id(topic.id),
            $set(
              "nbPosts"         -> nbPosts,
              "lastPostId"      -> lastPost.??(_.id),
              "updatedAt"       -> lastPost.map(_.createdAt),
              "nbPostsTroll"    -> nbPostsTroll,
              "lastPostIdTroll" -> lastPostTroll.??(_.id),
              "updatedAtTroll"  -> lastPostTroll.map(_.createdAt),
            ),
          )
          .void
    } yield ()
}
