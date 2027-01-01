package lila.notify

import play.api.libs.json._

import lila.common.Json.instantWrites
import lila.common.LightUser

final class JSONHandlers(getLightUser: LightUser.GetterSync) {

  implicit val notificationWrites: Writes[Notification] = new Writes[Notification] {

    private def writeBody(notificationContent: NotificationContent) = {
      notificationContent match {
        case MentionedInThread(mentionedBy, topic, _, _, postId) =>
          Json.obj(
            "mentionedBy" -> getLightUser(mentionedBy.value),
            "topic"       -> topic.value,
            "postId"      -> postId.value,
          )
        case InvitedToStudy(invitedBy, studyName, studyId) =>
          Json.obj(
            "invitedBy" -> getLightUser(invitedBy.value),
            "studyName" -> studyName.value,
            "studyId"   -> studyId.value,
          )
        case PrivateMessage(senderId, text) =>
          Json.obj(
            "user" -> getLightUser(senderId.value),
            "text" -> text.value,
          )
        case TeamJoined(id, name) =>
          Json.obj(
            "id"   -> id.value,
            "name" -> name.value,
          )
        case ReportedBanned => Json.obj()
        case TitledTournamentInvitation(id, text) =>
          Json.obj(
            "id"   -> id,
            "text" -> text,
          )
        case TournamentReminder(id, date) =>
          Json.obj(
            "id"   -> id,
            "date" -> date,
          )
        case ArrangementReminder(id, tid, users) =>
          Json.obj(
            "id"    -> id,
            "tid"   -> tid,
            "users" -> users.map(getLightUser),
          )
        case ArrangementConfirmation(id, tid, user) =>
          Json.obj(
            "id"   -> id,
            "tid"  -> tid,
            "user" -> getLightUser(user),
          )
        case TournamentCoOrganizer(id, name, by) =>
          Json.obj(
            "id"   -> id,
            "name" -> name,
            "by"   -> getLightUser(by),
          )
        case GameEnd(gameId, opponentId, win) =>
          Json.obj(
            "id"       -> gameId.value,
            "opponent" -> opponentId.map(_.value).flatMap(getLightUser),
            "win"      -> win.map(_.value),
          )
        case PausedGame(gameId, opponentId) =>
          Json.obj(
            "id"       -> gameId.value,
            "opponent" -> opponentId.map(_.value).flatMap(getLightUser),
          )
        case _: PlanStart  => Json.obj()
        case _: PlanExpire => Json.obj()
        case RatingRefund(perf, points) =>
          Json.obj(
            "perf"   -> perf,
            "points" -> points,
          )
        case CorresAlarm(gameId, opponent) =>
          Json.obj(
            "id" -> gameId,
            "op" -> opponent,
          )
        case GenericLink(url, title, text, icon) =>
          Json.obj(
            "url"   -> url,
            "title" -> title,
            "text"  -> text,
            "icon"  -> icon,
          )
        case ArticlePublished(id) =>
          Json.obj(
            "id" -> id,
          )
      }
    }

    def writes(notification: Notification) =
      Json.obj(
        "content" -> writeBody(notification.content),
        "type"    -> notification.content.key,
        "read"    -> notification.read.value,
        "date"    -> notification.createdAt,
      )
  }

  import lila.common.paginator.PaginatorJson._
  implicit val unreadWrites: Writes[Notification.UnreadCount] = Writes[Notification.UnreadCount] {
    v =>
      JsNumber(v.value)
  }
  implicit val andUnreadWrites: Writes[Notification.AndUnread] = Json.writes[Notification.AndUnread]
}
