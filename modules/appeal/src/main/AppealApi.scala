package lila.appeal

import org.joda.time.DateTime

import lila.db.dsl._
import lila.user.User

final class AppealApi(
    coll: Coll,
)(implicit ec: scala.concurrent.ExecutionContext) {

  import Appeal.Status
  import BsonHandlers._

  def mine(me: User): Fu[Option[Appeal]] = coll.byId[Appeal](me.id)

  def get(user: User) = coll.byId[Appeal](user.id)

  def exists(user: User) = coll.exists($id(user.id))

  // false if the suspect can't add more messages
  def post(text: String, me: User): Fu[Boolean] = {
    val msg = AppealMsg(by = me.id, text = text, at = DateTime.now)
    mine(me) flatMap {
      case None =>
        coll.insert
          .one(
            Appeal(
              _id = me.id,
              msgs = Vector(msg),
              status = Status.Unread,
              createdAt = msg.at,
              updatedAt = msg.at,
            ),
          )
          .inject(true)
          .recoverWith(lila.db.recoverDuplicateKey(_ => pushSuspectMsg(me.id, msg)))
      case Some(prev) if !prev.canAddMsg => fuFalse
      case Some(_)                       => pushSuspectMsg(me.id, msg)
    }
  }

  private def pushSuspectMsg(id: User.ID, msg: AppealMsg): Fu[Boolean] =
    pushMsg(id, msg) >> setStatus(id, List(Status.Read, Status.Closed), Status.Unread) inject true

  def reply(text: String, appeal: Appeal, mod: User): Funit =
    pushMsg(appeal.id, AppealMsg(by = mod.id, text = text, at = DateTime.now)) >>
      setStatus(appeal.id, List(Status.Unread), Status.Read)

  private def pushMsg(id: User.ID, msg: AppealMsg): Funit =
    coll.update.one($id(id), $push("msgs" -> msg) ++ $set("updatedAt" -> msg.at)).void

  private def setStatus(id: User.ID, from: List[Status], to: Status): Funit =
    coll.update.one($id(id) ++ $doc("status" $in from.map(_.key)), $set("status" -> to.key)).void

  def countUnread = coll.countSel($doc("status" -> Appeal.Status.Unread.key))

  def queue: Fu[List[Appeal]] =
    coll
      .find($doc("status" -> Appeal.Status.Unread.key))
      .sort($doc("updatedAt" -> 1))
      .cursor[Appeal]()
      .list(12) flatMap { unreads =>
      coll
        .find($doc("status" $ne Appeal.Status.Unread.key))
        .sort($doc("updatedAt" -> -1))
        .cursor[Appeal]()
        .list(20 - unreads.size) map {
        unreads ::: _
      }
    }

  def close(appeal: Appeal) =
    coll.updateField($id(appeal.id), "status", Status.Closed.key).void

  def open(appeal: Appeal) =
    coll.updateField($id(appeal.id), "status", appeal.openStatus.key).void

  def mute(appeal: Appeal) =
    coll.updateField($id(appeal.id), "status", Status.Muted.key).void
}
