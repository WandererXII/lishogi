package lila.study

import org.joda.time.DateTime

import lila.common.Iso
import lila.user.User

case class Study(
    _id: Study.Id,
    name: Study.Name,
    members: StudyMembers,
    position: Position.Ref,
    ownerId: User.ID,
    visibility: Study.Visibility,
    settings: Settings,
    from: Study.From,
    postGameStudy: Option[Study.PostGameStudy],
    likes: Study.Likes,
    description: Option[String] = none,
    topics: Option[StudyTopics] = none,
    icon: Option[String] = none,
    lang: Option[String] = none,
    createdAt: DateTime,
    updatedAt: DateTime,
) {

  import Study._

  def id = _id

  def owner = members get ownerId

  def isOwner(id: User.ID) = ownerId == id

  def isPostGameStudyWithOpponentPlayer(id: User.ID) =
    isOwner(User.lishogiId) && postGameStudy.exists(pgs =>
      pgs.withOpponent && pgs.findPlayer(id).isDefined,
    )

  def isMember(id: User.ID) = members contains id

  def canChat(id: User.ID) = Settings.UserSelection.allows(settings.chat, this, id.some)

  def canContribute(id: User.ID) =
    isOwner(id) || members.get(id).exists(_.canContribute) || id == User.lishogiId

  def isCurrent(c: Chapter.Like) = c.id == position.chapterId

  def withChapter(c: Chapter.Like): Study = if (isCurrent(c)) this else rewindTo(c)

  def rewindTo(c: Chapter.Like): Study =
    copy(position = Position.Ref(chapterId = c.id, path = Path.root))

  def isPublic  = visibility == Study.Visibility.Public
  def isPrivate = visibility == Study.Visibility.Private

  def isNew = (nowSeconds - createdAt.getSeconds) < 4

  def isOld = (nowSeconds - updatedAt.getSeconds) > 20 * 60

  def cloneFor(user: User): Study = {
    val owner = StudyMember(id = user.id, role = StudyMember.Role.Write)
    copy(
      _id = Study.makeId,
      members = StudyMembers(Map(user.id -> owner)),
      ownerId = owner.id,
      visibility = Study.Visibility.Private,
      from = Study.From.Study(id),
      postGameStudy = none,
      likes = Likes(1),
      createdAt = DateTime.now,
      updatedAt = DateTime.now,
    )
  }

  def nbMembers = members.members.size

  def topicsOrEmpty = topics | StudyTopics.empty

  def addTopics(ts: StudyTopics) =
    copy(
      topics = topics.fold(ts)(_ ++ ts).some,
    )
}

object Study {

  val maxChapters = 64

  object BSONFields {
    val id            = "_id"
    val name          = "name"
    val members       = "members"
    val position      = "position"
    val ownerId       = "ownerId"
    val visibility    = "visibility"
    val settings      = "settings"
    val from          = "from"
    val postGameStudy = "postGameStudy"
    val likes         = "likes"
    val description   = "description"
    val topics        = "topics"
    val icon          = "icon"
    val lang          = "lang"
    val createdAt     = "createdAt"
    val updatedAt     = "updatedAt"
    // denormalized, not part of the Study model
    val uids   = "uids"
    val likers = "likers"
    val views  = "views"
    val rank   = "rank"
  }

  case class Id(value: String) extends AnyVal with StringValue
  implicit val idIso: Iso.StringIso[Id] = Iso.string[Id](Id.apply, _.value)

  case class Name(value: String) extends AnyVal with StringValue
  implicit val nameIso: Iso.StringIso[Name] = Iso.string[Name](Name.apply, _.value)

  case class IdName(_id: Id, name: Name) {
    def id = _id
  }

  case class RecentStudy(
      _id: Id,
      name: Name,
      visibility: Visibility,
      icon: Option[String],
      updatedAt: DateTime,
  ) {
    def id = _id
  }

  case class MiniStudy(_id: Id, name: String, likes: Likes, createdAt: DateTime) {
    def id = _id
  }

  def toName(str: String) = Name(str.trim take 100)

  sealed trait Visibility {
    lazy val key = toString.toLowerCase
  }
  object Visibility {
    case object Private  extends Visibility
    case object Unlisted extends Visibility
    case object Public   extends Visibility
    val byKey = List(Private, Unlisted, Public).map { v =>
      v.key -> v
    }.toMap
  }

  case class Likes(value: Int) extends AnyVal
  case class Liking(likes: Likes, me: Boolean)

  case class Rank(value: DateTime) extends AnyVal
  object Rank {
    def compute(likes: Likes, createdAt: DateTime) =
      Rank {
        createdAt plusHours likesToHours(likes)
      }
    private def likesToHours(likes: Likes): Int =
      if (likes.value < 1) 0
      else (10 * math.log(likes.value) + 1).toInt * 24 * 10
  }

  case class GamePlayer(playerId: lila.game.Player.ID, userId: lila.game.Player.UserId)
  object GamePlayer {
    def fromGamePlayer(gp: lila.game.Player) =
      GamePlayer(gp.id, gp.userId)
  }

  case class PostGameStudy(
      gameId: lila.game.Game.ID,
      withOpponent: Boolean,
      sentePlayer: GamePlayer,
      gotePlayer: GamePlayer,
  ) {
    def players = List(sentePlayer, gotePlayer)
    def findPlayer(userId: User.ID): Option[GamePlayer] =
      players.find(_.userId.exists(_ == userId))
  }

  sealed trait From
  object From {
    case object Scratch         extends From
    case class Game(id: String) extends From
    case class Study(id: Id)    extends From
    case object Unknown         extends From
  }

  case class Data(
      name: String,
      visibility: String,
      computer: String,
      cloneable: String,
      chat: String,
      sticky: String,
      description: Option[String],
      icon: Option[String],
      lang: Option[String],
  ) {
    import Settings._
    def vis = Visibility.byKey.getOrElse(visibility, Visibility.Public)
    def settings =
      for {
        comp <- UserSelection.byKey get computer
        clon <- UserSelection.byKey get cloneable
        chat <- UserSelection.byKey get chat
        stic = sticky == "true"
      } yield Settings(comp, clon, chat, stic)
  }

  case class WithChapter(study: Study, chapter: Chapter)

  case class WithChapters(study: Study, chapters: Seq[Chapter.Name])

  case class WithActualChapters(study: Study, chapters: Seq[Chapter])

  case class WithChaptersAndLiked(study: Study, chapters: Seq[Chapter.Name], liked: Boolean)

  val idSize = 8

  def makeId = Id(lila.common.ThreadLocalRandom nextString idSize)

  def make(
      name: Name,
      ownerId: User.ID,
      from: From,
      id: Option[Study.Id] = none,
      settings: Option[Settings] = none,
      members: Option[List[StudyMember]] = none,
      postGameStudy: Option[PostGameStudy] = none,
      icon: Option[String] = none,
      lang: Option[String] = none,
  ) = {
    val membersMap = members.fold(
      Map(ownerId -> StudyMember(id = ownerId, role = StudyMember.Role.Write)),
    )(_.map(m => (m.id -> m)).toMap)
    Study(
      _id = id | makeId,
      name = name,
      members = StudyMembers(membersMap),
      position = Position.Ref(Chapter.Id(""), Path.root),
      ownerId = ownerId,
      visibility = Visibility.Public,
      settings = settings | Settings.init,
      from = from,
      postGameStudy = postGameStudy,
      likes = Likes(1),
      icon = icon,
      lang = lang,
      createdAt = DateTime.now,
      updatedAt = DateTime.now,
    )
  }
}
