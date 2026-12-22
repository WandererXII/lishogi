package lila.mod

import play.api.data.Forms._
import play.api.data._

import lila.common.EmailAddress
import lila.common.IpAddress
import lila.user.User
import lila.user.UserRepo

final class UserSearch(
    securityApi: lila.security.SecurityApi,
    userRepo: UserRepo,
)(implicit ec: scala.concurrent.ExecutionContext) {

  def apply(query: UserSearch.Query): Fu[List[User.WithEmails]] =
    (EmailAddress.from(query.q).map(searchEmail) orElse
      IpAddress.from(query.q).map(searchIp) getOrElse
      searchUsername(query.q)) flatMap userRepo.withEmailsU

  private def searchIp(ip: IpAddress) =
    securityApi recentUserIdsByIp ip map (_.reverse) flatMap userRepo.usersFromSecondary

  private def searchUsername(username: String) = userRepo named username map (_.toList)

  private def searchEmail(email: EmailAddress): Fu[List[User]] = {
    val normalized = email.normalize
    userRepo.byEmail(normalized) flatMap { current =>
      userRepo.byPrevEmail(normalized) map current.toList.:::
    }
  }
}

object UserSearch {

  case class Query(q: String)

  def exact(q: String) = Query(q)

  val form = Form(
    mapping(
      "q" -> nonEmptyText,
    )(Query.apply)(Query.unapply),
  )
}
