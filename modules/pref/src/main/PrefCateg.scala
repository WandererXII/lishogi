package lila.pref

sealed abstract class PrefCateg(val slug: String)

object PrefCateg {

  case object Board   extends PrefCateg("board")
  case object Players extends PrefCateg("players")
  case object Game    extends PrefCateg("game")
  case object Privacy extends PrefCateg("privacy")

  val all: List[PrefCateg] = List(Board, Players, Game, Privacy)

  // old slugs, still linked from outside
  val renamed: Map[String, PrefCateg] = Map(
    "game-display"  -> Board,
    "game-behavior" -> Game,
    "shogi-clock"   -> Game,
  )

  def apply(slug: String) = all find (_.slug == slug)
}
