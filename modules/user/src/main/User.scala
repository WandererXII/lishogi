package lila.user

import scala.concurrent.duration._

import play.api.i18n.Lang

import org.joda.time.DateTime
import reactivemongo.api.bson.BSONDocumentHandler

import lila.common.EmailAddress
import lila.common.LightUser
import lila.common.NormalizedEmailAddress
import lila.rating.PerfType

case class User(
    id: User.ID,
    username: String,
    perfs: Perfs,
    count: Count,
    enabled: Boolean,
    roles: List[String],
    profile: Option[Profile] = None,
    toints: Int = 0,
    playTime: Option[User.PlayTime],
    title: Option[Title] = None,
    createdAt: DateTime,
    seenAt: Option[DateTime],
    kid: Boolean,
    lang: Option[String],
    plan: Plan,
    totpSecret: Option[TotpSecret] = None,
    marks: UserMarks = UserMarks.empty,
) extends Ordered[User] {

  override def equals(other: Any) =
    other match {
      case u: User => id == u.id
      case _       => false
    }

  override def hashCode: Int = id.hashCode

  override def toString =
    s"User $username(${perfs.bestRating}) games:${count.game}${marks.troll ?? " troll"}${marks.engine ?? " engine"}"

  def light = LightUser(
    id = id,
    name = username,
    title = title.map(_.value),
    isPatron = isPatron,
    countryCode = countryInfo.map(_.code),
  )

  def realNameOrUsername = profileOrDefault.nonEmptyRealName(realLang) | username

  def realLang = lang flatMap Lang.get

  def compare(other: User) = id compareTo other.id

  def disabled = !enabled

  def canPalantir = !kid && !marks.troll

  def usernameWithBestRating = s"$username (${perfs.bestRating})"

  def titleUsername = title.fold(username)(t => s"$t $username")

  def titleUsernameWithBestRating =
    title.fold(usernameWithBestRating) { t =>
      s"$t $usernameWithBestRating"
    }

  def profileOrDefault = profile | Profile.default

  def countryInfo = profileOrDefault.countryInfo

  def countryCode = profile.flatMap(_.countryCode)

  def hasGames = count.game > 0

  def hasTitle = title.exists(Title.BOT !=)

  lazy val seenRecently: Boolean = timeNoSee < User.seenRecently

  def timeNoSee: Duration = (nowMillis - (seenAt | createdAt).getMillis).millis

  def lame = marks.boost || marks.engine

  def lameOrTroll      = lame || marks.troll
  def lameOrAlt        = lame || marks.alt
  def lameOrTrollOrAlt = lameOrTroll || marks.alt

  def withMarks(f: UserMarks => UserMarks) = copy(marks = f(marks))

  def lightCount = User.LightCount(light, count.game)

  private def bestOf(perfTypes: List[PerfType], nb: Int) =
    perfTypes.sortBy { pt =>
      -(perfs(pt).nb)
    } take nb

  def best8Perfs: List[PerfType] = bestOf(User.firstRow, 4) ::: bestOf(User.secondRow, 4)

  def best6Perfs: List[PerfType] = bestOf(User.firstRow ::: User.secondRow, 6)

  def best3Perfs: List[PerfType] = bestOf(User.firstRow, 3)

  def hasEstablishedRating(pt: PerfType) = perfs(pt).established

  def isPatron = plan.active

  def activePlan: Option[Plan] = if (plan.active) Some(plan) else None

  def createdSinceDays(days: Int) = createdAt isBefore DateTime.now.minusDays(days)

  def is(name: String) = id == User.normalize(name)
  def is(other: User)  = id == other.id

  def isBot = title has Title.BOT
  def noBot = !isBot

  def rankable = noBot && !marks.rankban

  def addRole(role: String) = copy(roles = role :: roles)

  def isVerified   = roles.exists(_ contains "ROLE_VERIFIED")
  def isSuperAdmin = roles.exists(_ contains "ROLE_SUPER_ADMIN")
  def isAdmin      = roles.exists(_ contains "ROLE_ADMIN") || isSuperAdmin
  def isApiHog     = roles.exists(_ contains "ROLE_API_HOG")

}

object User {

  type ID = String

  type CredentialCheck = ClearPassword => Boolean
  case class LoginCandidate(user: User, check: CredentialCheck) {
    import LoginCandidate._
    def apply(p: PasswordAndToken): Result = {
      val res =
        if (check(p.password)) user.totpSecret.fold[Result](Success(user)) { tp =>
          p.token.fold[Result](MissingTotpToken) { token =>
            if (tp verify token) Success(user) else InvalidTotpToken
          }
        }
        else InvalidUsernameOrPassword
      lila.mon.user.auth.count(res.success).increment()
      res
    }
    def option(p: PasswordAndToken): Option[User] = apply(p).toOption
  }
  object LoginCandidate {
    sealed abstract class Result(val toOption: Option[User]) {
      def success = toOption.isDefined
    }
    case class Success(user: User)        extends Result(user.some)
    case object InvalidUsernameOrPassword extends Result(none)
    case object MissingTotpToken          extends Result(none)
    case object InvalidTotpToken          extends Result(none)
  }

  val anonymous = "Anonymous"
  val lishogiId = "lishogi"

  val seenRecently = 2.minutes

  case class GDPRErase(user: User)  extends AnyVal
  case class Erased(value: Boolean) extends AnyVal

  case class LightPerf(user: LightUser, perfKey: String, rating: Int, progress: Int)
  case class LightCount(user: LightUser, count: Int)

  case class Emails(current: Option[EmailAddress], previous: Option[NormalizedEmailAddress]) {
    def list = current.toList ::: previous.toList
  }
  case class WithEmails(user: User, emails: Emails)

  case class ClearPassword(value: String) extends AnyVal {
    override def toString = "ClearPassword(****)"
  }
  case class TotpToken(value: String) extends AnyVal
  case class PasswordAndToken(password: ClearPassword, token: Option[TotpToken])

  case class Speaker(
      username: String,
      title: Option[Title],
      enabled: Boolean,
      marks: Option[UserMarks],
      kid: Option[Boolean],
  ) {
    def isBot   = title has Title.BOT
    def isTroll = marks.exists(_.troll)
    def isKid   = kid has true
    def isLame  = marks.exists(m => m.engine || m.boost)
  }

  case class Contact(
      _id: ID,
      kid: Option[Boolean],
      marks: Option[UserMarks],
      roles: Option[List[String]],
      createdAt: DateTime,
      enabled: Boolean,
  ) {
    def id                     = _id
    def isKid                  = ~kid
    def isTroll                = marks.exists(_.troll)
    def isVerified             = roles.exists(_ contains "ROLE_VERIFIED")
    def isApiHog               = roles.exists(_ contains "ROLE_API_HOG")
    def isDaysOld(days: Int)   = createdAt isBefore DateTime.now.minusDays(days)
    def isHoursOld(hours: Int) = createdAt isBefore DateTime.now.minusHours(hours)
  }
  case class Contacts(orig: Contact, dest: Contact)

  case class PlayTime(total: Int, tv: Int) {
    import org.joda.time.Period
    def totalPeriod      = new Period(total * 1000L)
    def tvPeriod         = new Period(tv * 1000L)
    def nonEmptyTvPeriod = (tv > 0) option tvPeriod
  }
  implicit def playTimeHandler: BSONDocumentHandler[PlayTime] =
    reactivemongo.api.bson.Macros.handler[PlayTime]

  // what usernames are like -- also split into further parts for clearer signup error messages
  val usernameRegex  = """(?i)[a-z][\w-]{0,28}[a-z0-9]""".r
  val usernamePrefix = """(?i)[a-z].*""".r
  val usernameSuffix = """(?i).*[a-z0-9]""".r
  val usernameChars  = """(?i)[\w-]*""".r

  def couldBeUsername(str: User.ID) = usernameRegex.matches(str)

  // at least 2 chars long
  private val startOfUsernameRegex         = """(?i)[a-z0-9][\w-]{1,29}""".r
  def couldBeStartOfUsername(str: User.ID) = startOfUsername(str).isDefined

  def startOfUsername(str: String): Option[String] =
    Some(str.trim.takeWhile(_ != ' ')).filter(startOfUsernameRegex.matches).map(normalize)

  def normalize(username: String) = username.toLowerCase

  object BSONFields {
    val id                   = "_id"
    val username             = "username"
    val perfs                = "perfs"
    val count                = "count"
    val enabled              = "enabled"
    val roles                = "roles"
    val profile              = "profile"
    val toints               = "toints"
    val playTime             = "time"
    val createdAt            = "createdAt"
    val seenAt               = "seenAt"
    val kid                  = "kid"
    val lang                 = "lang"
    val title                = "title"
    def glicko(perf: String) = s"$perfs.$perf.gl"
    val email                = "email"
    val verbatimEmail        = "verbatimEmail"
    val mustConfirmEmail     = "mustConfirmEmail"
    val prevEmail            = "prevEmail"
    val colorIt              = "colorIt"
    val plan                 = "plan"
    val bpass                = "bpass"
    val totpSecret           = "totp"
    val changedCase          = "changedCase"
    val marks                = "marks"
    val erasedAt             = "erasedAt"
    val blind                = "blind"
  }

  import lila.db.BSON
  import lila.db.dsl._

  implicit val userBSONHandler: BSON[User] = new BSON[User] {

    import BSONFields._
    import Title.titleBsonHandler
    import UserMarks.marksBsonHandler
    import reactivemongo.api.bson.BSONDocument
    import reactivemongo.api.bson.BSONHandler
    implicit private def countHandler: BSON[Count]                    = Count.countBSONHandler
    implicit private def profileHandler: BSONDocumentHandler[Profile] = Profile.profileBSONHandler
    implicit private def perfsHandler: BSON[Perfs]                    = Perfs.perfsBSONHandler
    implicit private def planHandler: BSONDocumentHandler[Plan]       = Plan.planBSONHandler
    implicit private def totpSecretHandler: BSONHandler[TotpSecret] =
      TotpSecret.totpSecretBSONHandler

    def reads(r: BSON.Reader): User = {
      val userTitle = r.getO[Title](title)
      User(
        id = r str id,
        username = r str username,
        perfs = r.getO[Perfs](perfs).getOrElse(Perfs.default),
        count = r.get[Count](count),
        enabled = r bool enabled,
        roles = ~r.getO[List[String]](roles),
        profile = r.getO[Profile](profile),
        toints = r nIntD toints,
        playTime = r.getO[PlayTime](playTime),
        createdAt = r date createdAt,
        seenAt = r dateO seenAt,
        kid = r boolD kid,
        lang = r strO lang,
        title = userTitle,
        plan = r.getO[Plan](plan) | Plan.empty,
        totpSecret = r.getO[TotpSecret](totpSecret),
        marks = r.getO[UserMarks](marks) | UserMarks.empty,
      )
    }

    def writes(w: BSON.Writer, o: User) =
      BSONDocument(
        id         -> o.id,
        username   -> o.username,
        perfs      -> o.perfs,
        count      -> o.count,
        enabled    -> o.enabled,
        roles      -> o.roles.some.filter(_.nonEmpty),
        profile    -> o.profile,
        toints     -> w.intO(o.toints),
        playTime   -> o.playTime,
        createdAt  -> o.createdAt,
        seenAt     -> o.seenAt,
        kid        -> w.boolO(o.kid),
        lang       -> o.lang,
        title      -> o.title,
        plan       -> o.plan.nonEmpty,
        totpSecret -> o.totpSecret,
        marks      -> o.marks.nonEmpty,
      )
  }

  implicit val speakerHandler: BSONDocumentHandler[Speaker] =
    reactivemongo.api.bson.Macros.handler[Speaker]
  implicit val contactHandler: BSONDocumentHandler[Contact] =
    reactivemongo.api.bson.Macros.handler[Contact]

  private val firstRow: List[PerfType] =
    List(
      PerfType.RealTime,
      PerfType.Correspondence,
    )
  private val secondRow: List[PerfType] = List(
    PerfType.Minishogi,
    PerfType.Chushogi,
    PerfType.Annanshogi,
    PerfType.Kyotoshogi,
    PerfType.Checkshogi,
    PerfType.Dobutsu,
  )
}
