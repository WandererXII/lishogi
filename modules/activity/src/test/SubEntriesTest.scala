package lila.activity

import activities._
import org.specs2.mutable.Specification

import lila.study.Study

class SubEntriesTest extends Specification {

  "Posts +" should {
    "keep the newest maxSubEntries posts of a 200 post day" in {
      val p = (1 to 200).foldLeft(PostsZero.zero)((acc, i) => acc + PostId(s"p$i"))
      p.value.size must_== maxSubEntries
      p.value.head must_== PostId("p200")
      p.value.last must_== PostId(s"p${200 - maxSubEntries + 1}")
    }
  }

  "Simuls +" should {
    "cap and stay distinct" in {
      val s0 = (1 to 50).foldLeft(SimulsZero.zero)((acc, i) => acc + SimulId(s"s$i"))
      val s  = s0 + SimulId("s50")
      s.value.size must_== maxSubEntries
      s.value.distinct.size must_== maxSubEntries
      s.value.head must_== SimulId("s50")
    }
  }

  "Studies +" should {
    "not duplicate the same study" in {
      val s = (1 to 20).foldLeft(StudiesZero.zero)((acc, _) => acc + Study.Id("a"))
      s.value must_== List(Study.Id("a"))
    }
    "keep other studies when one repeats" in {
      val s0 = (1 to 15).foldLeft(StudiesZero.zero)((acc, i) => acc + Study.Id(s"s$i"))
      val s  = (1 to 20).foldLeft(s0)((acc, _) => acc + Study.Id("s15"))
      s.value.size must_== 15
      s.value.head must_== Study.Id("s15")
    }
  }
}
