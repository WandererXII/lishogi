package lila.security

import java.time.Instant

import lila.common.IpAddress
import lila.user.User

case class Dated[V](value: V, date: Instant) extends Ordered[Dated[V]] {
  def compare(other: Dated[V]) = other.date compareTo date
  def map[X](f: V => X)        = copy(value = f(value))
  def seconds                  = date.getSeconds
}

case class AuthInfo(user: User.ID, hasFp: Boolean)

case class FingerPrintedUser(user: User, hasFingerPrint: Boolean)

case class UserSession(
    _id: String,
    ip: IpAddress,
    ua: String,
    date: Option[Instant],
) {

  def id = _id

}

case class IpAndFp(ip: IpAddress, fp: Option[String], user: User.ID)

case class LameNameCheck(value: Boolean) extends AnyVal
