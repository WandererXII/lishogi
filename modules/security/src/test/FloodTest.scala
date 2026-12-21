package lila.security

import scala.concurrent.duration._

import org.joda.time.Instant
import org.specs2.mutable.Specification

class FloodTest extends Specification {

  import Flood._

  def isDup = duplicateMessage _

  def m(s: String) = Message(s, Instant.now)

  val str = "Implementation uses dynamic programming (Wagner–Fischer algorithm)"
  val msg = m(str)

  "find duplicate" should {
    "same" in {
      isDup(msg, Nil) must beFalse
      isDup(msg, List(m("foo"))) must beFalse
      isDup(msg, List(msg)) must beTrue
      isDup(msg, List(m("foo"), msg)) must beTrue
      isDup(msg, List(m("foo"), msg, m("bar"))) must beTrue
      isDup(msg, List(m("foo"), m("bar"), msg)) must beFalse
    }
    "levenshtein" in {
      isDup(msg, List(m(s"$str!"))) must beTrue
      isDup(msg, List(m(s"-$str"))) must beTrue
      isDup(msg, List(m(s"$str!!"))) must beTrue
      isDup(msg, List(m(s"$str!!!!"))) must beTrue
      isDup(msg, List(m(str.take(str.length - 1)))) must beTrue
      isDup(msg, List(m(str.take(str.length / 2)))) must beFalse
      isDup(msg, List(m(s"$str$str"))) must beFalse

      isDup(m("hey"), List(m(s"hey!"))) must beTrue
      isDup(m("hey"), List(m(s"hey!!"))) must beFalse
    }
  }

  "allowMessage" should {
    "still reject the 6th quick message and duplicates" in {
      val f = new Flood(1.minute)
      List("alpha one", "bravo two two", "charlie three!!", "delta 4444 x", "echo zzzzzzzzzz").map(
        f.allowMessage("u", _),
      ) must_== List.fill(5)(true)
      f.allowMessage("u", "completely different text xyz") must beFalse
      val g = new Flood(1.minute)
      g.allowMessage("v", "hello there") must beTrue
      g.allowMessage("v", "hello there") must beFalse
    }
  }
}
