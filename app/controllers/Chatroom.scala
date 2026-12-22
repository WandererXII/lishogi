package controllers

import lila.app._

final class Chatroom(env: Env) extends LilaController(env) {

  def get =
    AuthBody { implicit ctx => _ =>
      ctx.noKid ?? {
        NoLame {
          for {
            version <- env.chatroom.version(lila.chat.Chat.chatroomId)
            chat    <- env.chatroom.get(ctx.me)
          } yield (
            Ok(views.html.chatroom.show(chat, version))
          )
        }
      }
    }

}
