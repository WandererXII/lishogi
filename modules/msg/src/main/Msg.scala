package lila.msg

import java.time.Instant

import lila.user.User

case class Msg(
    text: String,
    user: User.ID,
    date: Instant,
) {

  def asLast =
    Msg.Last(
      text = text take 60,
      user = user,
      date = date,
      read = false,
    )
}

object Msg {

  case class Last(
      text: String,
      user: User.ID,
      date: Instant,
      read: Boolean,
  )

  def make(text: String, user: User.ID): Option[Msg] = {
    val cleanText = text.trim
    cleanText.nonEmpty option Msg(
      text = cleanText take 10_000,
      user = user,
      date = nowInstant,
    )
  }
}
