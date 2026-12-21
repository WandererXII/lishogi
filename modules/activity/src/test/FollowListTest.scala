package lila.activity

import activities._
import org.specs2.mutable.Specification

class FollowListTest extends Specification {

  // what the view shows after the listed names
  private def more(l: FollowList) = (l.actualNb - l.ids.size) atLeast 0

  "FollowList +" should {
    "list names plus a count adding up to the total after 20 follows" in {
      val l = (1 to 20).foldLeft(FollowList(Nil, None))((l, i) => l + i.toString)
      l.ids.size must_== maxSubEntries
      l.actualNb must_== 20
      l.ids.size + more(l) must_== 20
    }
    "still add up after unfollows of listed users" in {
      val l0 = (1 to 20).foldLeft(FollowList(Nil, None))((l, i) => l + i.toString)
      val l  = l0.ids.take(10).foldLeft(l0)(_ - _)
      l.ids.size must_== 5
      l.actualNb must_== 10
      l.ids.size + more(l) must_== l.actualNb
    }
  }

  "FollowList -" should {
    "remove from a short list" in {
      FollowList(List("a", "b"), None) - "a" must_== FollowList(List("b"), None)
    }
    "be a no-op for an absent id" in {
      val l = FollowList(List("a"), None)
      l - "z" must_== l
    }
    "decrement nb" in {
      val ids = (1 to 15).map(_.toString).toList
      val l   = FollowList(ids, Some(20)) - "3"
      l.ids.size must_== 14
      l.nb must_== Some(19)
      l.actualNb must_== 19
    }
    "drop nb once it no longer exceeds ids" in {
      val l = FollowList(List("a", "b"), Some(2)) - "a"
      l.nb must_== None
      l.actualNb must_== 1
    }
    "drop an emptied list in removeIn" in {
      val f = Follows(Some(FollowList(List("a"), None)), None).removeIn("a")
      f.in must_== None
      f.isEmpty must_== true
    }
  }
}
