package lila.streamer

import org.joda.time.DateTime

import lila.user.User

case class Streamer(
    _id: Streamer.Id, // user ID
    listed: Streamer.Listed,
    approval: Streamer.Approval,
    picturePath: Option[Streamer.PicturePath],
    name: Streamer.Name,
    headline: Option[Streamer.Headline],
    description: Option[Streamer.Description],
    twitch: Option[Streamer.Twitch],
    youTube: Option[Streamer.YouTube],
    liveAt: Option[DateTime], // last seen streaming
    createdAt: DateTime,
    updatedAt: DateTime,
) {

  def id = _id

  def userId = _id.value

  def is(user: User) = userId == user.id

  def hasPicture = picturePath.isDefined

  def isListed = listed.value && approval.granted

  def completeEnough = {
    twitch.isDefined || youTube.isDefined
  } && hasPicture
}

object Streamer {

  def make(user: User) =
    Streamer(
      _id = Id(user.id),
      listed = Listed(true),
      approval = Approval(
        requested = false,
        granted = false,
        ignored = false,
        tier = 0,
        chatEnabled = true,
        lastGrantedAt = none,
      ),
      picturePath = none,
      name = Name(user.realNameOrUsername),
      headline = none,
      description = none,
      twitch = none,
      youTube = none,
      liveAt = none,
      createdAt = DateTime.now,
      updatedAt = DateTime.now,
    )

  object BSONFields {
    val id                = "_id"
    val listed            = "listed"
    val approval          = "approval"
    val approvalRequested = s"$approval.requested"
    val approvalGranted   = s"$approval.granted"
    val approvalIgnored   = s"$approval.ignored"
    val approvalTier      = s"$approval.tier"
    val picturePath       = "picturePath"
    val name              = "name"
    val headline          = "headline"
    val description       = "description"
    val twitch            = "twitch"
    val twitchUserId      = s"$twitch.userId"
    val youTube           = "youTube"
    val youTubeChannelId  = s"$youTube.channelId"
    val liveAt            = "liveAt"
    val createdAt         = "createdAt"
    val updatedAt         = "updatedAt"
  }

  case class Id(value: User.ID)     extends AnyVal with StringValue
  case class Listed(value: Boolean) extends AnyVal
  case class Approval(
      requested: Boolean,   // user requests a mod to approve
      granted: Boolean,     // a mod approved
      ignored: Boolean,     // further requests are ignored
      tier: Int,            // homepage featuring tier
      chatEnabled: Boolean, // embed chat inside lishogi
      lastGrantedAt: Option[DateTime],
  ) {
    def inQueue = requested && !ignored

    def after(decision: Decision) =
      decision match {
        case Decision.Approve =>
          copy(
            granted = true,
            requested = false,
            ignored = false,
            // featured by default, but keep a zero tier set by a mod after an earlier approval
            tier = if (!granted && lastGrantedAt.isEmpty) tier.max(1) else tier,
            lastGrantedAt = DateTime.now.some,
          )
        case Decision.Decline  => copy(granted = false, requested = false)
        case Decision.Ignore   => copy(granted = false, requested = false, ignored = true)
        case Decision.Unignore => copy(ignored = false)
      }
  }

  sealed abstract class Decision(val key: String, val done: String)
  object Decision {
    case object Approve  extends Decision("approve", "approved")
    case object Decline  extends Decision("decline", "not approved")
    case object Ignore   extends Decision("ignore", "requests ignored")
    case object Unignore extends Decision("unignore", "requests no longer ignored")

    val all = List(Approve, Decline, Ignore, Unignore)

    def apply(key: String): Option[Decision] = all.find(_.key == key)
  }

  case class PicturePath(value: String) extends AnyVal with StringValue
  case class Name(value: String)        extends AnyVal with StringValue
  case class Headline(value: String)    extends AnyVal with StringValue
  case class Description(value: String) extends AnyVal with StringValue

  case class Twitch(userId: String) {
    def fullUrl = s"https://www.twitch.tv/$userId"
  }
  object Twitch {
    private val UserIdRegex = """([a-zA-Z0-9](?:\w{2,24}+))""".r
    private val UrlRegex    = ("""twitch\.tv/""" + UserIdRegex + "").r.unanchored
    // https://www.twitch.tv/chessnetwork
    def parseUserId(str: String): Option[String] =
      str match {
        case UserIdRegex(u) => u.some
        case UrlRegex(u)    => u.some
        case _              => none
      }
  }

  case class YouTube(channelId: String) {
    def fullUrl = s"https://www.youtube.com/channel/$channelId/live"
  }
  object YouTube {
    private val ChannelIdRegex = """^(UC[\w-]{22})$""".r
    private val ChannelIdUrlRegex =
      """(?:https?://)?(?:www\.)?youtube\.com/channel/(UC[\w-]{22})""".r.unanchored

    def parseChannelId(str: String): Option[String] =
      str match {
        case ChannelIdRegex(c)    => c.some
        case ChannelIdUrlRegex(c) => c.some
        case _                    => none
      }
  }

  case class WithUser(streamer: Streamer, user: User)
  case class WithUserAndStream(streamer: Streamer, user: User, stream: Option[Stream]) {
    def withoutStream = WithUser(streamer, user)

    def redirectToLiveUrl: Option[String] =
      stream ?? { s =>
        streamer.twitch.ifTrue(s.twitch).map(_.fullUrl) orElse
          streamer.youTube.ifTrue(s.youTube).map(_.fullUrl)
      }
  }

  case class ModChange(list: Option[Boolean], decline: Boolean)

  val maxTier = 10

  val tierChoices = (0 to maxTier).map(t => t -> t.toString)

  def canApply(u: User) = (u.count.game >= 1 && u.createdSinceDays(1)) || u.hasTitle || u.isVerified
}
