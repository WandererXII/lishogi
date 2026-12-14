package lila.security

import Store.DedupInfo
import Store.dedupIds
import org.specs2.mutable.Specification

class StoreDedupTest extends Specification {

  // newest first, as returned by the dedup query
  private val sessions = List(
    DedupInfo("a1", "1.1.1.1", "ua"),
    DedupInfo("b1", "2.2.2.2", "ua"),
    DedupInfo("a2", "1.1.1.1", "ua"),
    DedupInfo("a3", "1.1.1.1", "ua"),
    DedupInfo("c1", "1.1.1.1", "other"),
  )

  "dedup" should {
    "return the older duplicate sessions, which are deleted and uncached" in {
      dedupIds(sessions, "x").toSet must_== Set("a2", "a3")
    }
    "never return the current session" in {
      dedupIds(sessions, "a3").toSet must_== Set("a2")
    }
    "return nothing without duplicates" in {
      dedupIds(sessions.filterNot(_.ip == "1.1.1.1"), "x") must beEmpty
    }
  }
}
