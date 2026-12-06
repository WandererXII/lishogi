package lila.playban

import lila.chat.Chat
import lila.chat.ChatApi
import lila.game.Pov
import lila.i18n.I18nKey
import lila.i18n.{ I18nKeys => trans }

final private class PlaybanFeedback(
    chatApi: ChatApi,
    lightUser: lila.common.LightUser.Getter,
)(implicit ec: scala.concurrent.ExecutionContext) {

  def abort(pov: Pov): Unit = tell(pov, trans.playbanWarningAbort)

  def noStart(pov: Pov): Unit = tell(pov, trans.playbanWarningNoStart)

  def rageQuit(pov: Pov): Unit = tell(pov, trans.playbanWarningRageQuit)

  def sitting(pov: Pov): Unit = tell(pov, trans.playbanWarningSitting)

  def sandbag(pov: Pov): Unit = tell(pov, trans.playbanWarningSandbag)

  // `key:<i18nKey>:<username>`, translated by the chat client (ui/chat discussion.ts)
  private def tell(pov: Pov, key: I18nKey): Unit =
    pov.player.userId foreach { userId =>
      lightUser(userId) foreach { light =>
        val message = s"key:${key.key}:${light.fold(userId)(_.name)}"
        chatApi.system(Chat.Id(pov.gameId), message, _.Round, volatile = true)
      }
    }
}
