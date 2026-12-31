package lila.pref

import org.specs2.mutable.Specification

class PrefStatsTest extends Specification {

  import PrefStats._

  "PrefStats.toShares" should {
    "count users without a value or with an unknown one as default" in {
      toShares(
        BoardTheme,
        List(Option.empty[String] -> 50, "nope".some -> 10, "wood".some -> 20, "oak".some -> 20),
      ) must_==
        List(Share("wood", 80), Share("oak", 20))
    }
    "leave out options below 1% without rounding them up" in {
      toShares(BoardTheme, List("wood".some -> 9801, "oak".some -> 100, "blue".some -> 99)) must_==
        List(Share("wood", 98), Share("oak", 1))
    }
    "ignore unknown languages and merge English" in {
      toShares(
        Language,
        List(Option.empty[String] -> 100, "en-GB".some -> 2, "en-US".some -> 1, "ja-JP".some -> 1),
      ) must_== List(Share("en", 75), Share("ja-JP", 25))
    }
    "handle no users" in {
      toShares(BoardTheme, Nil) must beEmpty
    }
  }
}
