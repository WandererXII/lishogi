package lila.simul

import org.joda.time.DateTime
import org.specs2.mutable.Specification

import lila.user.User

class SimulFormNameTest extends Specification {

  def user(name: String, title: Option[String] = None) =
    User(
      id = User.normalize(name),
      username = name,
      perfs = lila.user.Perfs.default,
      count = lila.user.Count.default,
      enabled = true,
      roles = Nil,
      playTime = None,
      title = title.map(lila.user.Title.apply),
      createdAt = DateTime.now,
      seenAt = None,
      kid = false,
      lang = None,
      plan = lila.user.Plan.empty,
    )

  def resubmit(u: User) = {
    val filled = SimulForm.create(u)
    filled.bind(filled.data)
  }

  "simul create form" should {
    "accept its prefilled name for usernames with _ and -" in {
      List(user("foo_bar"), user("a-b_c"), user("x_y", Some("LM"))) map { u =>
        resubmit(u).errors must beEmpty
      }
    }
    "still reject other characters and lishogi" in {
      val f = SimulForm.create(user("foo"))
      f.bind(f.data + ("name" -> "foo$bar")).errors.map(_.key) must_== List("name")
      f.bind(f.data + ("name" -> "my lishogi simul")).errors.map(_.key) must_== List("name")
    }
  }
}
