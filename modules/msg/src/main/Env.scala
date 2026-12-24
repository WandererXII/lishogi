package lila.msg

import com.softwaremill.macwire._

import lila.common.Bus
import lila.common.config._
import lila.hub.actorApi.socket.remote.TellUserIn
import lila.user.User

@Module
final class Env(
    db: lila.db.Db,
    lightUserApi: lila.user.LightUserApi,
    isOnline: lila.socket.IsOnline,
    userRepo: lila.user.UserRepo,
    userCache: lila.user.Cached,
    relationApi: lila.relation.RelationApi,
    prefApi: lila.pref.PrefApi,
    notifyApi: lila.notify.NotifyApi,
    cacheApi: lila.memo.CacheApi,
    spam: lila.security.Spam,
    shutup: lila.hub.actors.Shutup,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    system: akka.actor.ActorSystem,
    scheduler: akka.actor.Scheduler,
) {

  private val colls = wire[MsgColls]

  lazy val json = wire[MsgJson]

  private lazy val notifier = wire[MsgNotify]

  private lazy val security = wire[MsgSecurity]

  lazy val api: MsgApi = wire[MsgApi]

  lazy val search = wire[MsgSearch]

  def cli =
    new lila.common.Cli {
      def process = { case "msg" :: "multi" :: orig :: dests :: words =>
        api.cliMultiPost(orig, dests.split(',').toIndexedSeq, words mkString " ")
      }
    }

  Bus.subscribeFuns(
    "gdprErase" -> { case User.GDPRErase(user) =>
      api.erase(user).logFailure(logger).unit
    },
    "msgSystemSend" -> { case lila.hub.actorApi.msg.SystemMsg(userId, text) =>
      api.systemPost(userId, text).unit
    },
    "remoteSocketIn:msgRead" -> { case TellUserIn(userId, msg) =>
      msg str "d" map User.normalize foreach { api.setRead(userId, _) }
    },
    "remoteSocketIn:msgSend" -> { case TellUserIn(userId, msg) =>
      for {
        obj  <- msg obj "d"
        dest <- obj str "dest" map User.normalize
        text <- obj str "text"
        id = obj str "id" map (_ take 16) // lets the sender's client tell which message was refused
      } api
        .post(userId, dest, text)
        .logFailure(logger)
        .nevermind(MsgApi.PostResult.Invalid)
        .foreach {
          case MsgApi.PostResult.Success => ()
          case res                       =>
            // tell the sender, whose client shows the message optimistically
            Bus.publish(
              lila.hub.actorApi.socket.SendTo(
                userId,
                lila.socket.Socket.makeMessage(
                  "msgReject",
                  play.api.libs.json.Json
                    .obj(
                      "dest"   -> dest,
                      "reason" -> (if (res == MsgApi.PostResult.Limited) "limit" else "reject"),
                    )
                    .add("id" -> id),
                ),
              ),
              "socketUsers",
            )
        }
    },
  )
}

private class MsgColls(db: lila.db.Db) {
  val thread = db(CollName("msg_thread"))
  val msg    = db(CollName("msg_msg"))
}
