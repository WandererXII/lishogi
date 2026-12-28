package lila.study

import org.joda.time.DateTime
import reactivemongo.akkastream.AkkaStreamCursor
import reactivemongo.akkastream.cursorProducer
import reactivemongo.api._

import lila.db.AsyncColl
import lila.db.dsl._
import lila.user.User

final class StudyRepo(private[study] val coll: AsyncColl)(implicit
    ec: scala.concurrent.ExecutionContext,
) {

  import BSONHandlers._
  import Study.{ BSONFields => F }

  private[study] val projection = $doc(
    F.uids   -> false,
    F.likers -> false,
    F.views  -> false,
    F.rank   -> false,
  )

  def byId(id: Study.Id) = coll(_.one[Study]($id(id), projection.some))

  def byOrderedIds(ids: Seq[Study.Id]) = coll(_.byOrderedIds[Study, Study.Id](ids)(_.id))

  def sortedCursor(
      selector: Bdoc,
      sort: Bdoc,
      readPreference: ReadPreference = readPref,
  ): Fu[AkkaStreamCursor[Study]] =
    coll.map(_.find(selector).sort(sort).cursor[Study](readPreference))

  def exists(id: Study.Id) = coll(_.exists($id(id)))

  private[study] def selectOwnerId(ownerId: User.ID)   = $doc(F.ownerId -> ownerId)
  private[study] def selectMemberId(memberId: User.ID) = $doc(F.uids -> memberId)
  private[study] val selectPublic = $doc(
    F.visibility -> VisibilityHandler.writeTry(Study.Visibility.Public).get,
  )
  private[study] val selectPrivateOrUnlisted = F.visibility $ne VisibilityHandler
    .writeTry(Study.Visibility.Public)
    .get
  private[study] def selectLiker(userId: User.ID) = $doc(F.likers -> userId)
  private[study] def selectContributorId(userId: User.ID) =
    selectMemberId(userId) ++ // use the index
      $doc(F.ownerId $ne userId) ++
      $doc(s"${F.members}.$userId.role" -> "w")
  private[study] def selectTopic(topic: StudyTopic) = $doc(F.topics -> topic)
  private[study] def postGameStudy(exists: Boolean) = $doc(F.postGameStudy $exists exists)
  private[study] def selectLangByCode(code: Option[String]) =
    code ?? { c => $doc(F.lang -> c) }

  def countByOwner(ownerId: User.ID) = coll(_.countSel(selectOwnerId(ownerId)))

  def postGameStudyWithOpponent(gameId: lila.game.Game.ID): Fu[Option[Study]] =
    coll(
      _.find(
        $doc(s"${F.postGameStudy}.withOpponent" -> true) ++ $doc(
          s"${F.postGameStudy}.gameId" -> gameId,
        ),
        projection.some,
      ).one[Study],
    )

  def insert(s: Study): Funit =
    coll {
      _.insert.one {
        StudyBSONHandler.writeTry(s).get ++ $doc(
          F.uids   -> s.members.ids,
          F.likers -> List(s.ownerId),
          F.rank   -> Study.Rank.compute(s.likes, s.createdAt),
        )
      }
    }.void

  def updateSomeFields(s: Study): Funit =
    coll {
      _.update
        .one(
          $id(s.id),
          $set(
            F.position    -> s.position,
            F.name        -> s.name,
            F.settings    -> s.settings,
            F.visibility  -> s.visibility,
            F.description -> ~s.description,
            F.updatedAt   -> DateTime.now,
            F.icon        -> s.icon,
            F.lang        -> s.lang,
          ) ++ (if (s.lang.isEmpty) $unset(F.lang) else $empty),
        )
    }.void

  def updateTopics(s: Study): Funit =
    coll {
      _.update
        .one(
          $id(s.id),
          $set(F.topics -> s.topics, F.updatedAt -> DateTime.now),
        )
    }.void

  def delete(s: Study): Funit = coll(_.delete.one($id(s.id))).void

  def deleteByIds(ids: List[Study.Id]): Funit = coll(_.delete.one($inIds(ids))).void

  def membersById(id: Study.Id): Fu[Option[StudyMembers]] =
    coll(_.primitiveOne[StudyMembers]($id(id), F.members))

  def setPosition(studyId: Study.Id, position: Position.Ref): Funit =
    coll(
      _.update
        .one(
          $id(studyId),
          $set(
            F.position  -> position,
            F.updatedAt -> DateTime.now,
          ),
        ),
    ).void

  def resetPosition(study: Study): Funit =
    coll(_.update.one($id(study.id), $set(F.position -> study.position))).void

  def incViews(study: Study) = coll.map(_.incFieldUnchecked($id(study.id), F.views))

  def updateNow(s: Study): Funit =
    coll.map(_.updateFieldUnchecked($id(s.id), F.updatedAt, DateTime.now))

  def addMember(study: Study, member: StudyMember): Funit =
    coll {
      _.update
        .one(
          $id(study.id),
          $set(s"${F.members}.${member.id}" -> member) ++ $addToSet(F.uids -> member.id),
        )
    }.void

  def removeMember(study: Study, userId: User.ID): Funit =
    coll {
      _.update
        .one(
          $id(study.id),
          $unset(s"${F.members}.$userId") ++ $pull(F.uids -> userId),
        )
    }.void

  def setRole(study: Study, userId: User.ID, role: StudyMember.Role): Funit =
    coll {
      _.update
        .one(
          $id(study.id),
          $set(s"${F.members}.$userId.role" -> role),
        )
    }.void

  def uids(studyId: Study.Id): Fu[Set[User.ID]] =
    coll(_.primitiveOne[Set[User.ID]]($id(studyId), F.uids)) dmap (~_)

  private val idNameProjection = $doc(F.name -> true)

  def publicIdNames(ids: List[Study.Id]): Fu[List[Study.IdName]] =
    coll(
      _.find($inIds(ids) ++ selectPublic, idNameProjection.some).cursor[Study.IdName]().list(),
    ) map { found =>
      val byId = found.map(s => s.id -> s).toMap
      ids.distinct.flatMap(byId.get)
    }

  private val recentStudyProjection = $doc(
    F.name       -> true,
    F.visibility -> true,
    F.icon       -> true,
    F.updatedAt  -> true,
  )

  def recentByOwner(userId: User.ID, nb: Int) =
    coll {
      _.find(selectOwnerId(userId), recentStudyProjection.some)
        .sort($sort desc F.updatedAt)
        .cursor[Study.RecentStudy](readPref)
        .list(nb)
    }

  // heavy AF. Only use for GDPR.
  private[study] def allIdsByOwner(userId: User.ID): Fu[List[Study.Id]] =
    coll(_.distinctEasy[Study.Id, List](F.id, selectOwnerId(userId), readPref))

  private[study] def allByMember(userId: User.ID): Fu[List[Study]] =
    coll(_.find(selectMemberId(userId), projection.some).cursor[Study](readPref).list())

  private[study] def removeMemberFromAll(userId: User.ID): Funit =
    coll {
      _.update
        .one(
          selectMemberId(userId),
          $unset(s"${F.members}.$userId") ++ $pull(F.uids -> userId),
          multi = true,
        )
    }.void

  def recentByContributor(userId: User.ID, nb: Int) =
    coll {
      _.find(selectContributorId(userId), recentStudyProjection.some)
        .sort($sort desc F.updatedAt)
        .cursor[Study.RecentStudy](readPref)
        .list(nb)
    }

  private val miniStudyProjection = $doc(
    F.name      -> true,
    F.ownerId   -> true,
    F.likes     -> true,
    F.createdAt -> true,
  )
  def hot(nb: Int) =
    coll {
      _.find(selectPublic ++ postGameStudy(false), miniStudyProjection.some)
        .sort($sort desc F.rank)
        .cursor[Study.MiniStudy](readPref)
        .list(nb)
    }

  def isContributor(studyId: Study.Id, userId: User.ID) =
    coll(_.exists($id(studyId) ++ $doc(s"${F.members}.$userId.role" -> "w")))

  def isMember(studyId: Study.Id, userId: User.ID) =
    coll(_.exists($id(studyId) ++ (s"${F.members}.$userId" $exists true)))

  def like(studyId: Study.Id, userId: User.ID, v: Boolean): Fu[Study.Likes] =
    coll { c =>
      c.update.one(
        $id(studyId),
        if (v) $addToSet(F.likers -> userId) else $pull(F.likers -> userId),
      ) >> {
        countLikes(studyId).flatMap {
          case None                     => fuccess(Study.Likes(0))
          case Some((likes, createdAt)) =>
            // Multiple updates may race to set denormalized likes and rank,
            // but values should be approximately correct, match a real like
            // count (though perhaps not the latest one), and any uncontended
            // query will set the precisely correct value.
            c.update.one(
              $id(studyId),
              $set(F.likes -> likes, F.rank -> Study.Rank.compute(likes, createdAt)),
            ) inject likes
        }
      }
    }

  def liked(study: Study, user: User): Fu[Boolean] =
    coll(_.exists($id(study.id) ++ selectLiker(user.id)))

  def filterLiked(user: User, studyIds: Seq[Study.Id]): Fu[Set[Study.Id]] =
    studyIds.nonEmpty ??
      coll(_.primitive[Study.Id]($inIds(studyIds) ++ selectLiker(user.id), F.id).dmap(_.toSet))

  def resetAllRanks: Fu[Int] =
    coll {
      _.find(
        $empty,
        $doc(F.likes -> true, F.createdAt -> true).some,
      )
        .cursor[Bdoc]()
        .foldWhileM(0) { (count, doc) =>
          ~(for {
            id        <- doc.getAsOpt[Study.Id](F.id)
            likes     <- doc.getAsOpt[Study.Likes](F.likes)
            createdAt <- doc.getAsOpt[DateTime](F.createdAt)
          } yield coll {
            _.update
              .one(
                $id(id),
                $set(F.rank -> Study.Rank.compute(likes, createdAt)),
              )
          }.void) inject Cursor.Cont(count + 1)
        }
    }

  private[study] def isAdminMember(study: Study, userId: User.ID): Fu[Boolean] =
    coll(_.exists($id(study.id) ++ $doc(s"${F.members}.$userId.admin" -> true)))

  private def countLikes(studyId: Study.Id): Fu[Option[(Study.Likes, DateTime)]] =
    coll {
      _.aggregateWith[Bdoc]() { framework =>
        import framework._
        List(
          Match($id(studyId)),
          Project(
            $doc(
              F.id        -> false,
              F.likes     -> $doc("$size" -> s"$$${F.likers}"),
              F.createdAt -> true,
            ),
          ),
        )
      }.headOption
    }.map { docOption =>
      for {
        doc       <- docOption
        likes     <- doc.getAsOpt[Study.Likes](F.likes)
        createdAt <- doc.getAsOpt[DateTime](F.createdAt)
      } yield likes -> createdAt
    }
}
