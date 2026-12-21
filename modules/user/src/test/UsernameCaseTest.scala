package lila.user

import org.specs2.mutable.Specification

class UsernameCaseTest extends Specification {

  val kelvin = "\u212Aai" // KELVIN SIGN, lowercases to "kai"

  "couldBeUsername" in {
    kelvin.toLowerCase must_== "kai"
    User.couldBeUsername(kelvin) must beFalse
    User.couldBeUsername("Kai") must beTrue
    User.couldBeUsername("Some_user-1") must beTrue
  }

  def user(name: String) = User(
    id = name.toLowerCase,
    username = name,
    perfs = Perfs.default,
    count = Count.default,
    enabled = true,
    roles = Nil,
    playTime = None,
    createdAt = org.joda.time.DateTime.now,
    seenAt = None,
    kid = false,
    lang = None,
    plan = Plan.empty,
  )

  "username case form" in {
    val form = new UserForm(null)
    def ok(current: String, proposed: String) =
      !form.username(user(current)).bind(Map("username" -> proposed)).hasErrors
    ok("kai", "Kai") must beTrue
    ok("kai", kelvin) must beFalse
    ok("kai", "kai") must beFalse
    ok("kai", "Bob") must beFalse
  }
}
