package lila.coach

import org.joda.time.DateTime

case class Coach(
    _id: Coach.Id, // user ID
    listed: Coach.Listed,
    available: Coach.Available,
    approved: Coach.Approved,
    profile: CoachProfile,
    picturePath: Option[Coach.PicturePath],
    user: Coach.User,
    languages: List[String],
    createdAt: DateTime,
    updatedAt: DateTime,
) {

  def id = _id

  def is(user: lila.user.User) = id.value == user.id

  def hasPicture = picturePath.isDefined

  def isListed = listed.value && approved.value

}

object Coach {

  def make(user: lila.user.User) =
    Coach(
      _id = Id(user.id),
      listed = Listed(false),
      available = Available(true),
      approved = Approved(true),
      profile = CoachProfile(),
      picturePath = None,
      user = User(user.perfs.bestStandardRating, user.seenAt | user.createdAt),
      languages = user.lang.toList,
      createdAt = DateTime.now,
      updatedAt = DateTime.now,
    )

  case class WithUser(coach: Coach, user: lila.user.User)

  object BSONFields {
    val id          = "_id"
    val listed      = "listed"
    val available   = "available"
    val approved    = "approved"
    val profile     = "profile"
    val picturePath = "picturePath"
    val user        = "user"
    val userRating  = s"$user.rating"
    val userSeenAt  = s"$user.seenAt"
    val languages   = "languages"
    val createdAt   = "createdAt"
    val updatedAt   = "updatedAt"
  }

  case class Id(value: String)          extends AnyVal with StringValue
  case class Listed(value: Boolean)     extends AnyVal
  case class Available(value: Boolean)  extends AnyVal
  case class Approved(value: Boolean)   extends AnyVal
  case class PicturePath(value: String) extends AnyVal with StringValue
  case class User(rating: Int, seenAt: DateTime)
}
