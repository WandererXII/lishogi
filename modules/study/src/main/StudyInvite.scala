package lila.study

import scala.concurrent.duration._

import lila.db.dsl._
import lila.i18n.I18nKeys.{ study => trans }
import lila.i18n.defaultLang
import lila.notify.InvitedToStudy
import lila.notify.Notification
import lila.notify.NotifyApi
import lila.pref.Pref
import lila.relation.Block
import lila.relation.Follow
import lila.relation.Relation
import lila.user.User

final private class StudyInvite(
    studyRepo: StudyRepo,
    userRepo: lila.user.UserRepo,
    notifyApi: NotifyApi,
    prefApi: lila.pref.PrefApi,
    relationApi: lila.relation.RelationApi,
)(implicit ec: scala.concurrent.ExecutionContext) {

  private val notifyRateLimit = new lila.memo.RateLimit[User.ID](
    credits = 500,
    duration = 1 day,
    key = "study.invite.user",
  )

  private val maxMembers = 30

  def apply(
      byUserId: User.ID,
      study: Study,
      invitedUsername: String,
      getIsPresent: User.ID => Fu[Boolean],
      role: StudyMember.Role = StudyMember.Role.Read,
  ): Fu[User] =
    for {
      inviter <- userRepo.named(byUserId) orFail "No such inviter"
      lang = inviter.realLang | defaultLang
      canInvite <- fuccess(
        study.isOwner(byUserId) || study.isPostGameStudyWithOpponentPlayer(byUserId),
      ) >>| studyRepo.isAdminMember(study, byUserId)
      _ <- !canInvite ?? fufail[Unit](trans.onlyOwnerCanInvite.txt()(lang))
      _ <- (study.nbMembers >= maxMembers) ?? fufail[Unit](
        trans.maxMembersX.txt(maxMembers)(lang),
      )
      invited <-
        userRepo
          .named(invitedUsername)
          .map(_.filterNot(_.id == User.lishogiId)) orFail trans.noSuchUser.txt()(lang)
      _         <- study.members.contains(invited) ?? fufail[Unit](trans.alreadyMember.txt()(lang))
      relation  <- relationApi.fetchRelation(invited.id, byUserId)
      _         <- relation.has(Block) ?? fufail[Unit](trans.userDoesNotWantToJoin.txt()(lang))
      isPresent <- getIsPresent(invited.id)
      _ <-
        if (isPresent) funit
        else
          prefApi.getPref(invited).map(_.studyInvite).flatMap {
            case Pref.StudyInvite.ALWAYS => funit
            case Pref.StudyInvite.NEVER  => fufail(trans.noStudyInvitations.txt()(lang))
            case Pref.StudyInvite.FRIEND =>
              if (relation.has(Follow)) funit
              else fufail(trans.onlyFriendsInvitations.txt()(lang))
          }
      _ <- studyRepo.addMember(study, StudyMember.make(invited, role))
      _ <- !isPresent ?? notify(study, inviter, invited, relation)
    } yield invited

  def getInvitedUser(inviter: User, invitedUsername: String): Fu[User] = {
    val lang = inviter.realLang | defaultLang
    for {
      invited <-
        userRepo
          .named(invitedUsername)
          .map(_.filterNot(_.id == User.lishogiId)) orFail trans.noSuchUser.txt()(lang)
      _        <- (inviter.id == invited.id) ?? fufail[Unit](trans.cannotInviteYourself.txt()(lang))
      relation <- relationApi.fetchRelation(invited.id, inviter.id)
      _        <- relation.has(Block) ?? fufail[Unit](trans.userDoesNotWantToJoin.txt()(lang))
      _ <- prefApi.getPref(invited).map(_.studyInvite).flatMap {
        case Pref.StudyInvite.ALWAYS => funit
        case Pref.StudyInvite.NEVER  => fufail(trans.noStudyInvitations.txt()(lang))
        case Pref.StudyInvite.FRIEND =>
          if (relation.has(Follow)) funit
          else fufail(trans.onlyFriendsInvitations.txt()(lang))
      }
    } yield invited
  }

  def notify(study: Study, inviter: User, invited: User): Funit =
    relationApi.fetchRelation(invited.id, inviter.id) flatMap {
      notify(study, inviter, invited, _)
    }

  private def notify(
      study: Study,
      inviter: User,
      invited: User,
      relation: Option[Relation],
  ): Funit = {
    val shouldNotify = !inviter.marks.troll || relation.has(Follow)
    val rateLimitCost =
      if (relation has Follow) 10
      else if (inviter.roles has "ROLE_COACH") 20
      else if (inviter.hasTitle) 20
      else if (inviter.perfs.bestRating >= 2000) 50
      else if (invited.hasTitle) 200
      else 100
    shouldNotify ?? notifyRateLimit(inviter.id, rateLimitCost) {
      val notificationContent = InvitedToStudy(
        InvitedToStudy.InvitedBy(inviter.id),
        InvitedToStudy.StudyName(study.name.value),
        InvitedToStudy.StudyId(study.id.value),
      )
      val notification = Notification.make(Notification.Notifies(invited.id), notificationContent)
      notifyApi.addNotification(notification)
    }(funit)
  }

  def admin(study: Study, user: User): Funit =
    studyRepo.coll {
      _.update
        .one(
          $id(study.id.value),
          $set(s"${Study.BSONFields.members}.${user.id}" -> $doc("role" -> "w", "admin" -> true)) ++
            $addToSet(Study.BSONFields.uids -> user.id),
        )
    }.void
}
