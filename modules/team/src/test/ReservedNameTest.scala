package lila.team

import org.specs2.mutable.Specification

class ReservedNameTest extends Specification {
  "nameToId" should {
    "avoid reserved urls" in {
      List("New", "me!", "LEADER", "All", "Requests", "Search", "autocomplete", "Of!")
        .map(Team.nameToId) must_== List(
        "n-new",
        "n-me",
        "n-leader",
        "n-all",
        "n-requests",
        "n-search",
        "n-autocomplete",
        "n-of",
      )
    }
    "keep other names" in {
      Team.nameToId("New team") must_== "new-team"
      Team.nameToId("Alle") must_== "alle"
    }
    "make a random id for non latin names" in {
      Team.nameToId("将棋チーム") must haveSize(8)
    }
  }
}
