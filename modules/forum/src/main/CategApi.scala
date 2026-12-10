package lila.forum

import lila.common.paginator._
import lila.db.dsl._
import lila.user.User

final class CategApi(env: Env)(implicit ec: scala.concurrent.ExecutionContext) {

  import BSONHandlers._

  def list(teams: Iterable[String], forUser: Option[User]): Fu[List[CategView]] =
    for {
      categs <- env.categRepo withTeams teams
      views <- (categs map {
        withVisibleCounts(_, forUser) flatMap { categ =>
          env.postApi get (categ lastPostId forUser) flatMap {
            _ ?? { case (topic, post) =>
              env.topicApi.withVisibleCounts(topic, forUser) dmap { t =>
                (t, post, env.postApi.lastPageOf(t, forUser)).some
              }
            }
          } dmap { CategView(categ, _, forUser) }
        }
      }).sequenceFu
    } yield views

  // see TopicApi.withVisibleCounts
  private def withVisibleCounts(categ: Categ, forUser: Option[User]): Fu[Categ] =
    if (forUser.exists(_.marks.troll)) {
      val postRepo = env.postRepo forUser forUser
      for {
        nbTopics <- env.topicRepo.forUser(forUser) countByCateg categ
        nbPosts  <- postRepo countByCateg categ
        lastPost <- postRepo lastByCateg categ
      } yield categ.copy(
        nbTopicsTroll = nbTopics,
        nbPostsTroll = nbPosts,
        lastPostIdTroll = lastPost.??(_.id),
      )
    } else fuccess(categ)

  def makeTeam(slug: String, name: String): Funit =
    env.categRepo.nextPosition flatMap { position =>
      val categ = Categ(
        _id = teamSlug(slug),
        name = name,
        desc = "Forum of the team " + name,
        pos = position,
        team = slug.some,
        nbTopics = 0,
        nbPosts = 0,
        lastPostId = "",
        nbTopicsTroll = 0,
        nbPostsTroll = 0,
        lastPostIdTroll = "",
      )
      val topic = Topic.make(
        categId = categ.slug,
        slug = slug + "-forum",
        name = name + " forum",
        userId = User.lishogiId,
        troll = false,
        hidden = false,
      )
      val post = Post.make(
        topicId = topic.id,
        author = none,
        userId = User.lishogiId.some,
        ip = none,
        text =
          "Welcome to the %s forum!\nOnly members of the team can post here, but everybody can read." format name,
        number = 1,
        troll = false,
        hidden = topic.hidden,
        lang = "en".some,
        categId = categ.id,
        modIcon = None,
      )
      env.categRepo.coll.insert.one(categ).void >>
        env.postRepo.coll.insert.one(post).void >>
        env.topicRepo.coll.insert.one(topic withPost post).void >>
        env.categRepo.addPost(post, newTopic = true)
    }

  def show(
      slug: String,
      page: Int,
      forUser: Option[User],
  ): Fu[Option[(Categ, Paginator[TopicView])]] =
    env.categRepo bySlug slug flatMap {
      _ ?? { categ =>
        env.topicApi.paginator(categ, page, forUser) dmap { (categ, _).some }
      }
    }

  // run in env.sequencer, or it can overwrite newer counts
  def denormalize(categ: Categ): Funit =
    for {
      nbTopics      <- env.topicRepo countByCateg categ
      nbPosts       <- env.postRepo countByCateg categ
      lastPost      <- env.postRepo lastByCateg categ
      nbTopicsTroll <- env.topicRepo.unsafe countByCateg categ
      nbPostsTroll  <- env.postRepo.unsafe countByCateg categ
      lastPostTroll <- env.postRepo.unsafe lastByCateg categ
      _ <-
        env.categRepo.coll.update
          .one(
            $id(categ.id),
            $set(
              "nbTopics"        -> nbTopics,
              "nbPosts"         -> nbPosts,
              "lastPostId"      -> lastPost.??(_.id),
              "nbTopicsTroll"   -> nbTopicsTroll,
              "nbPostsTroll"    -> nbPostsTroll,
              "lastPostIdTroll" -> lastPostTroll.??(_.id),
            ),
          )
          .void
    } yield ()
}
