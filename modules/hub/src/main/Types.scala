package lila.hub

object LightTeam {
  type TeamID   = String
  type TeamName = String
}
case class LightTeam(_id: LightTeam.TeamID, name: LightTeam.TeamName) {
  def id   = _id
  def pair = id -> name
}
