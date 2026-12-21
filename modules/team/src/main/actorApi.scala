package lila.team
package actorApi

case class InsertTeam(team: Team)
case class RemoveTeam(id: String)
case class ChatKick(teamId: String, userIds: Iterable[String])
