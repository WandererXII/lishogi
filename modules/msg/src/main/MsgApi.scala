package lila.msg

import java.time.Instant
import scala.concurrent.duration._
import scala.util.Try

import play.api.i18n.Lang

import akka.stream.scaladsl._

import lila.common.Bus
import lila.common.LightUser
import lila.common.config.MaxPerPage
import lila.db.dsl._
import lila.user.User
import lila.user.UserRepo

final class MsgApi(
    colls: MsgColls,
    userRepo: UserRepo,
    cacheApi: lila.memo.CacheApi,
    lightUserApi: lila.user.LightUserApi,
    relationApi: lila.relation.RelationApi,
    json: MsgJson,
    notifier: MsgNotify,
    security: MsgSecurity,
    shutup: lila.hub.actors.Shutup,
    spam: lila.security.Spam,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    mat: akka.stream.Materializer,
) {

  val msgsPerPage = MaxPerPage(100)

  import BsonHandlers._

  def threadsOf(me: User): Fu[List[MsgThread]] =
    colls.thread
      .find(visibleThreadsOf(me.id, me.kid))
      .sort($sort desc "lastMsg.date")
      .cursor[MsgThread]()
      .list(50)
      .map(prioritize)

  private def prioritize(threads: List[MsgThread]) =
    threads.find(_.isPriority) match {
      case None        => threads
      case Some(found) => found :: threads.filterNot(_.isPriority)
    }

  def convoWith(
      me: User,
      username: String,
      beforeMillis: Option[Long] = None,
  ): Fu[Option[MsgConvo]] = {
    val userId   = User.normalize(username)
    val threadId = MsgThread.id(me.id, userId)
    val before = beforeMillis flatMap { millis =>
      Try(Instant.ofEpochMilli(millis)).toOption
    }
    (userId != me.id && (!me.kid || userId == User.lishogiId)) ?? lightUserApi
      .async(userId)
      .flatMap {
        _ ?? { contact =>
          for {
            _         <- setReadBy(threadId, me, userId)
            msgs      <- threadMsgsFor(threadId, me, before)
            relations <- relationApi.fetchRelations(me.id, userId)
            postable  <- security.may.post(me.id, userId)
          } yield MsgConvo(contact, msgs, relations, postable).some
        }
      }
  }

  def delete(me: User, username: String): Funit = {
    val threadId = MsgThread.id(me.id, User.normalize(username))
    colls.msg.update
      .one($doc("tid" -> threadId), $addToSet("del" -> me.id), multi = true) >>
      colls.thread.update
        .one($id(threadId), $addToSet("del" -> me.id))
        .void
  }

  def post(
      orig: User.ID,
      dest: User.ID,
      text: String,
      multi: Boolean = false,
  ): Fu[MsgApi.PostResult] =
    // no self-conversations (convoWith can't open them)
    Msg
      .make(text, orig)
      .filter(_ => orig != dest)
      .fold[Fu[MsgApi.PostResult]](
        fuccess(MsgApi.PostResult.Invalid),
      ) { msgPre =>
        val threadId = MsgThread.id(orig, dest)
        for {
          contacts <- userRepo.contacts(
            orig,
            dest,
          ) orFail s"Missing convo contact user $orig->$dest"
          thread <- colls.thread.byId[MsgThread](threadId.value)
          isNew = thread.isEmpty
          verdict <- security.can.post(contacts, msgPre.text, isNew, unlimited = multi)
          res <- verdict match {
            case MsgSecurity.Limit   => fuccess(MsgApi.PostResult.Limited)
            case MsgSecurity.Invalid => fuccess(MsgApi.PostResult.Invalid)
            case MsgSecurity.Block   => fuccess(MsgApi.PostResult.Bounced)
            case send: MsgSecurity.Send =>
              val msg =
                if (verdict == MsgSecurity.Spam) msgPre.copy(text = spam.replace(msgPre.text))
                else msgPre
              // a muted message in a thread that dest can see is still shown
              val hidden = send.mute && thread.forall(_ delBy dest)
              val msgWrite =
                colls.msg.insert.one(writeMsg(msg, threadId, delBy = hidden option dest))
              def threadUpdate =
                colls.thread.update
                  .one(
                    // dest may have made the thread visible meanwhile
                    $id(threadId) ++ hidden.??($doc("del" -> dest)),
                    $set("lastMsg" -> msg.asLast) ++
                      $pull(
                        // unset "deleted by receiver" unless the message is muted;
                        // multi posts keep the thread hidden for the sender
                        "del" $in ((!multi)
                          .option(orig)
                          .toList ::: (!send.mute).option(dest).toList),
                      ),
                  )
                  .void
              val threadWrite =
                if (isNew)
                  colls.thread.insert
                    .one {
                      writeThread(
                        MsgThread.make(orig, dest, msg),
                        delBy = List(
                          multi option orig,
                          send.mute option dest,
                        ).flatten,
                      )
                    }
                    .void
                    // a concurrent first post created the thread meanwhile
                    .recoverWith(lila.db.recoverDuplicateKey(_ => threadUpdate))
                else threadUpdate
              (msgWrite zip threadWrite).void >>- {
                if (!send.mute) {
                  notifier.onPost(threadId)
                  Bus.publish(
                    lila.hub.actorApi.socket.SendTo(
                      dest,
                      lila.socket.Socket.makeMessage("msgNew", json.renderMsg(msg)),
                    ),
                    "socketUsers",
                  )
                  shutup ! lila.hub.actorApi.shutup.RecordPrivateMessage(orig, dest, text)
                }
              } inject MsgApi.PostResult.Success
          }
        } yield res
      }

  def setRead(userId: User.ID, contactId: User.ID): Funit = {
    val threadId = MsgThread.id(userId, contactId)
    colls.thread
      .updateField(
        $id(threadId) ++ $doc("lastMsg.user" -> contactId),
        "lastMsg.read",
        true,
      )
      .flatMap { res =>
        (res.nModified > 0) ?? notifier.onRead(threadId, userId, contactId)
      }
  }

  def postPreset(dest: User, preset: MsgPreset): Funit =
    systemPost(
      dest.id,
      if (dest.realLang.exists(_.language == "ja")) preset.jaText else preset.enText,
    )

  def systemPost(destId: User.ID, text: String): Funit =
    post(User.lishogiId, destId, text, multi = true).void

  // text is made for the language of each recipient, if known
  def multiPost(
      orig: User,
      destSource: Source[User.ID, _],
      text: Option[Lang] => String,
  ): Funit =
    destSource
      .filter(orig.id !=)
      .mapAsync(4) { dest =>
        userRepo
          .langOf(dest)
          .flatMap { lang => post(orig.id, dest, text(lang), multi = true) }
          .void
          .logFailure(logger)
          .nevermind
      }
      .toMat(Sink.ignore)(Keep.right)
      .run()
      .void

  def cliMultiPost(orig: String, dests: Seq[User.ID], text: String): Fu[String] =
    userRepo named orig flatMap {
      case None         => fuccess(s"Unknown sender $orig")
      case Some(sender) => multiPost(sender, Source(dests), _ => text) inject "done"
    }

  def recentByForMod(user: User, nb: Int): Fu[List[MsgConvo]] =
    colls.thread
      .find($doc("users" -> user.id))
      .sort($sort desc "lastMsg.date")
      .cursor[MsgThread]()
      .list(nb)
      .flatMap {
        _.map { thread =>
          colls.msg
            .find($doc("tid" -> thread.id), msgProjection.some)
            .sort($sort desc "date")
            .cursor[Msg]()
            .list(10)
            .flatMap { msgs =>
              lightUserApi async thread.other(user) map { contact =>
                MsgConvo(
                  contact | LightUser.fallback(thread other user),
                  msgs,
                  lila.relation.Relations(none, none),
                  postable = false,
                )
              }
            }
        }.sequenceFu
      }

  def deleteAllBy(user: User): Funit =
    colls.thread.list[MsgThread]($doc("users" -> user.id)) flatMap { threads =>
      colls.thread.delete.one($doc("users" -> user.id)) >>
        colls.msg.delete.one($doc("tid" $in threads.map(_.id))) >>
        notifier.deleteAllBy(threads, user)
    }

  def erase(user: User): Funit =
    colls.thread.list[MsgThread]($doc("users" -> user.id)) flatMap { threads =>
      colls.msg.update.one(
        $doc("tid" $in threads.map(_.id), "user" -> user.id),
        $set("text"                              -> MsgApi.erasedText),
        multi = true,
      ) >>
        colls.thread.update.one(
          $doc("users"        -> user.id, "lastMsg.user" -> user.id),
          $set("lastMsg.text" -> MsgApi.erasedText),
          multi = true,
        ) >>
        notifier.deleteAllBy(threads, user)
    }

  // kids can only read their thread with lishogi; hidden threads (del) are left out
  private def visibleThreadsOf(userId: User.ID, kid: Boolean): Bdoc =
    (if (kid) $doc("users" $all List(userId, User.lishogiId))
     else $doc("users" -> userId)) ++ $doc("del" $ne userId)

  def unreadCount(me: User): Fu[Int] = unreadCountCache.get(me.id -> me.kid)

  private val unreadCountCache = cacheApi[(User.ID, Boolean), Int](256, "message.unreadCount") {
    _.expireAfterWrite(10 seconds)
      .buildAsyncFuture[(User.ID, Boolean), Int] { case (userId, kid) =>
        colls.thread.countSel(
          visibleThreadsOf(userId, kid) ++ $doc(
            "lastMsg.read" -> false,
            "lastMsg.user" $ne userId,
          ),
        )
      }
  }

  private val msgProjection = $doc("_id" -> false, "tid" -> false)

  private def threadMsgsFor(
      threadId: MsgThread.Id,
      me: User,
      before: Option[Instant],
  ): Fu[List[Msg]] =
    colls.msg
      .find(
        $doc("tid" -> threadId, "del" $ne me.id) ++ before.?? { b =>
          $doc("date" $lt b)
        },
        msgProjection.some,
      )
      .sort($sort desc "date")
      .cursor[Msg]()
      .list(msgsPerPage.value)

  private def setReadBy(threadId: MsgThread.Id, me: User, contactId: User.ID): Funit =
    colls.thread.updateField(
      $id(threadId) ++ $doc(
        "lastMsg.user" $ne me.id,
        "lastMsg.read" -> false,
      ),
      "lastMsg.read",
      true,
    ) flatMap { res =>
      (res.nModified > 0) ?? notifier.onRead(threadId, me.id, contactId)
    }
}

object MsgApi {

  private val erasedText = "<deleted>"

  sealed trait PostResult
  object PostResult {
    // muted messages (troll, spam, dirt) are stored on purpose and count as a success
    case object Success extends PostResult
    case object Invalid extends PostResult
    case object Limited extends PostResult
    case object Bounced extends PostResult
  }
}
