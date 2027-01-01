package lila.team

import java.time.Instant

import lila.user.User

case class Request(
    _id: String,
    team: String,
    user: String,
    message: String,
    date: Instant,
) {

  def id = _id
}

object Request {

  def makeId(team: Team.ID, user: User.ID) = s"$user@$team"

  def make(team: Team.ID, user: User.ID, message: String): Request =
    new Request(
      _id = makeId(team, user),
      user = user,
      team = team,
      message = message.trim,
      date = nowInstant,
    )
}

case class RequestWithUser(request: Request, user: User) {
  def id      = request.id
  def message = request.message
  def date    = request.date
  def team    = request.team
}

sealed trait Requesting
case class Joined(team: Team)   extends Requesting
case class Motivate(team: Team) extends Requesting
