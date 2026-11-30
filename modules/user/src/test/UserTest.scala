package lila.user

import org.specs2.mutable.Specification

class UserTest extends Specification {

  def canSignup(str: User.ID) =
    User.usernamePrefix.pattern.matcher(str).matches && User.usernameSuffix.pattern
      .matcher(str)
      .matches && User.usernameChars.pattern.matcher(str).matches

  "username regex" in {
    import User.couldBeUsername
    import User.couldBeStartOfUsername
    "bad prefix: cannot login" in {
      couldBeUsername("000") must beFalse
      couldBeUsername("0foo") must beFalse
      couldBeUsername("_foo") must beFalse
      couldBeUsername("-foo") must beFalse
    }

    "bad prefix: cannot signup" in {
      canSignup("000") must beFalse
      canSignup("0foo") must beFalse
      canSignup("_foo") must beFalse
      canSignup("-foo") must beFalse
    }

    "bad suffix" in {
      couldBeUsername("a_") must beFalse
      couldBeUsername("a_") must beFalse
    }

    "OK things" in {
      couldBeUsername("g-foo") must beTrue
      couldBeUsername("G_FOo") must beTrue
      couldBeUsername("g-foo") must beTrue
    }

    "start of username" in {
      couldBeStartOfUsername("ab") must beTrue
      couldBeStartOfUsername("abc_") must beTrue
      couldBeStartOfUsername("abc_abc") must beTrue
      couldBeStartOfUsername("abc-") must beTrue
      couldBeStartOfUsername("") must beFalse
      couldBeStartOfUsername("a") must beFalse // too short
      couldBeStartOfUsername("_") must beFalse
      couldBeStartOfUsername("-a") must beFalse
      couldBeStartOfUsername("--") must beFalse
      couldBeStartOfUsername("_abc") must beFalse
      couldBeStartOfUsername("a']bc") must beFalse
    }

    "normalized start of username" in {
      User.startOfUsername("abc") must beSome("abc")
      User.startOfUsername("abc ") must beSome("abc")
      User.startOfUsername(" Abc def") must beSome("abc")
      User.startOfUsername("a bc") must beNone
      User.startOfUsername("  ") must beNone
    }
  }

}
