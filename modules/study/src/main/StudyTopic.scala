package lila.study

import scala.concurrent.duration._
import scala.util.Try

import play.api.libs.json._

import reactivemongo.api.bson._

import lila.common.Future
import lila.common.Iso
import lila.db.AsyncColl
import lila.db.dsl._
import lila.user.User

case class StudyTopic(value: String) extends AnyVal with StringValue

object StudyTopic {

  val minLength = 2
  val maxLength = 50

  def fromStr(str: String): Option[StudyTopic] =
    str.trim match {
      case s if s.lengthIs >= minLength && s.lengthIs <= maxLength => StudyTopic(s).some
      case _                                                       => none
    }

  implicit val topicIso: Iso.StringIso[StudyTopic] =
    Iso.string[StudyTopic](StudyTopic.apply, _.value)
}

case class StudyTopics(value: List[StudyTopic]) extends AnyVal {

  def diff(other: StudyTopics) =
    StudyTopics {
      value.toSet.diff(other.value.toSet).toList
    }

  def ++(other: StudyTopics) =
    StudyTopics {
      value.toSet.++(other.value.toSet).toList
    }
}

object StudyTopics {

  val empty = StudyTopics(Nil)

  def fromStrs(strs: Seq[String]) =
    StudyTopics {
      strs.view
        .flatMap(StudyTopic.fromStr)
        .take(64)
        .toList
        .distinct
    }

  private case class TagifyTopic(value: String)
  implicit private val TagifyTopicReads: Reads[TagifyTopic] = Json.reads[TagifyTopic]

  // Tagify submits JSON; without it, the textarea has plain comma separated topics
  def fromForm(str: String): StudyTopics =
    fromStrs {
      Try(Json.parse(str)).toOption.flatMap(_.asOpt[List[TagifyTopic]]) match {
        case Some(topics) => topics.map(_.value)
        case None         => str.split("[,\r\n]").toList
      }
    }
}

final private class StudyTopicRepo(val coll: AsyncColl)
final private class StudyUserTopicRepo(val coll: AsyncColl)

final class StudyTopicApi(
    topicRepo: StudyTopicRepo,
    userTopicRepo: StudyUserTopicRepo,
    studyRepo: StudyRepo,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    system: akka.actor.ActorSystem,
) {

  import BSONHandlers.StudyTopicBSONHandler
  import BSONHandlers.StudyTopicsBSONHandler

  def byId(str: String): Fu[Option[StudyTopic]] =
    topicRepo.coll(_.byId[Bdoc](str)) dmap { _ flatMap docTopic }

  def findLike(str: String, myId: Option[User.ID], nb: Int = 10): Fu[StudyTopics] = {
    (str.lengthIs >= 2) ?? {
      val favsFu: Fu[List[StudyTopic]] =
        myId.?? { userId =>
          userTopics(userId).map {
            _.value.filter(_.value.toLowerCase startsWith str.toLowerCase) take nb
          }
        }
      favsFu flatMap { favs =>
        topicRepo
          .coll {
            _.find($doc("_id".$startsWith(str, "i")))
              .sort($sort.naturalAsc)
              .cursor[Bdoc](readPref)
              .list(nb)
          }
          .dmap { _ flatMap docTopic }
          .dmap { popular => (favs ::: popular).distinct take nb }
      }
    }
  } dmap StudyTopics.apply

  def userTopics(userId: User.ID): Fu[StudyTopics] =
    userTopicRepo.coll(_.byId(userId)).dmap {
      _.flatMap(_.getAsOpt[StudyTopics]("topics")) | StudyTopics.empty
    }

  def userTopics(user: User, str: String): Funit =
    userTopicRepo.coll {
      _.update.one(
        $id(user.id),
        $set("topics" -> StudyTopics.fromForm(str)),
        upsert = true,
      )
    }.void

  def userTopicsAdd(userId: User.ID, topics: StudyTopics): Funit =
    topics.value.nonEmpty ??
      userTopicRepo.coll {
        _.update
          .one(
            $id(userId),
            $addToSet("topics" -> $doc("$each" -> topics)),
            upsert = true,
          )
      }.void

  def eraseUserTopics(userId: User.ID): Funit =
    userTopicRepo.coll(_.delete.one($id(userId))).void

  def popular(nb: Int): Fu[StudyTopics] =
    topicRepo
      .coll {
        _.find($empty)
          .sort($sort.naturalAsc)
          .cursor[Bdoc]()
          .list(nb)
      }
      .dmap {
        _ flatMap docTopic
      }
      .dmap(StudyTopics.apply)

  private def docTopic(doc: Bdoc): Option[StudyTopic] =
    doc.getAsOpt[StudyTopic]("_id")

  private val recomputeWorkQueue = new lila.hub.DuctSequencer(
    maxSize = 1,
    timeout = 61 seconds,
    name = "studyTopicAggregation",
    logging = false,
  )

  def recompute(): Unit =
    recomputeWorkQueue(Future.makeItLast(60 seconds)(recomputeNow)).recover {
      case _: lila.hub.BoundedDuct.EnqueueException => ()
      case e: Exception => logger.warn("Can't recompute study topics!", e)
    }.unit

  private def recomputeNow: Funit =
    studyRepo.coll {
      _.aggregateWith[Bdoc]() { framework =>
        import framework._
        List(
          Match(
            $doc(
              Study.BSONFields.topics $exists true,
              Study.BSONFields.visibility -> "public",
            ),
          ),
          Project($doc(Study.BSONFields.topics -> true, Study.BSONFields.id -> false)),
          UnwindField(Study.BSONFields.topics),
          SortByFieldCount(Study.BSONFields.topics),
          Project($doc("_id" -> true)),
          Out(topicRepo.coll.name.value),
        )
      }.headOption
    }.void
}
