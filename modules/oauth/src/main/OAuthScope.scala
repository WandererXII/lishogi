package lila.oauth

sealed abstract class OAuthScope(val key: String) {
  override def toString = s"Scope($key)"
}

object OAuthScope {

  object Preference {
    case object Read  extends OAuthScope("preference:read")
    case object Write extends OAuthScope("preference:write")
  }

  object Email {
    case object Read extends OAuthScope("email:read")
  }

  object Challenge {
    case object Read  extends OAuthScope("challenge:read")
    case object Write extends OAuthScope("challenge:write")
  }

  object Study {
    case object Read  extends OAuthScope("study:read")
    case object Write extends OAuthScope("study:write")
  }

  object Tournament {
    case object Write extends OAuthScope("tournament:write")
  }

  object Puzzle {
    case object Read extends OAuthScope("puzzle:read")
  }

  object Team {
    case object Read  extends OAuthScope("team:read")
    case object Write extends OAuthScope("team:write")
  }

  object Msg {
    case object Write extends OAuthScope("msg:write")
  }

  object Board {
    case object Play extends OAuthScope("board:play")
  }

  object Bot {
    case object Play extends OAuthScope("bot:play")
  }

  object Web {
    case object Login  extends OAuthScope("web:login")
    case object Mobile extends OAuthScope("web:mobile")
  }

  case class Scoped(user: lila.user.User, scopes: List[OAuthScope])

  type Selector = OAuthScope.type => OAuthScope

  val all = List(
    Preference.Read,
    Preference.Write,
    Email.Read,
    Challenge.Read,
    Challenge.Write,
    Study.Read,
    Study.Write,
    Tournament.Write,
    Puzzle.Read,
    Team.Read,
    Team.Write,
    Msg.Write,
    Board.Play,
    Bot.Play,
    Web.Login,
    Web.Mobile,
  )

  def isWeb(scope: OAuthScope) = scope.key startsWith "web:"

  val allButWeb = all.filterNot(isWeb)

  val byKey: Map[String, OAuthScope] = all.map { s =>
    s.key -> s
  } toMap

  val grantableByKey: Map[String, OAuthScope] = allButWeb.map { s =>
    s.key -> s
  } toMap

  // limited to what the app calls
  private val impliedByMobile: Set[OAuthScope] = Set(
    Preference.Read,
    Challenge.Write,
    Puzzle.Read,
  )

  def satisfies(owned: List[OAuthScope], accepted: List[OAuthScope]): Boolean =
    accepted.isEmpty || accepted.exists { s =>
      owned.contains(s) || (owned.contains(Web.Mobile) && impliedByMobile(s))
    }

  def keyList(scopes: Iterable[OAuthScope]) = scopes.map(_.key) mkString ", "

  def select(selectors: Iterable[OAuthScope.type => OAuthScope]) =
    selectors.map(_(OAuthScope)).toList

  import reactivemongo.api.bson._

  import lila.db.dsl._
  implicit private[oauth] val scopeHandler: BSONHandler[OAuthScope] = tryHandler[OAuthScope](
    { case b: BSONString => OAuthScope.byKey.get(b.value) toTry s"No such scope: ${b.value}" },
    s => BSONString(s.key),
  )
}
