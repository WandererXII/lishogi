package lila.evalCache

import cats.data.NonEmptyList
import org.specs2.mutable.Specification

import shogi.format.usi.Usi

import lila.evalCache.EvalCacheEntry._
import lila.tree.Eval.Cp
import lila.tree.Eval.Score

class SelectorTrustPvsTest extends Specification {

  private val lines = List(
    "7g7f 3c3d 2g2f 8c8d 2f2e 8d8e 6i7h 4a3b",
    "2g2f 8c8d 2f2e 8d8e 6i7h 4a3b 2e2d 2c2d",
    "5g5f 3c3d 2h5h 8c8d 5f5e 8d8e 7g7f 8e8f",
    "6g6f 8c8d 7g7f 3c3d 2h6h 8d8e 8h7g 7a6b",
    "1g1f 3c3d 7g7f 8c8d 2g2f 8d8e 8h7g 3a4b",
    "9g9f 3c3d 7g7f 8c8d 2g2f 8d8e 8h7g 3a4b",
    "3g3f 8c8d 7g7f 3c3d 2g2f 8d8e 8h7g 3a4b",
  )
  private def pv(l: String) =
    Pv(Score.cp(Cp(10)), Moves(NonEmptyList.fromListUnsafe(l.split(' ').toList.flatMap(Usi.apply))))
  private def eval(nbPvs: Int, depth: Int, trust: Double, by: String, ls: List[String] = lines) =
    Eval(NonEmptyList.fromListUnsafe(ls.take(nbPvs).map(pv)), Knodes(5000), depth, by, Trust(trust))

  "selector" should {
    "not let a less trusted multi-pv eval evict a more trusted one" in {
      val mod  = eval(1, 30, 9999, "mod")
      val low  = eval(5, 99, 0.5, "low")
      val kept = EvalCacheSelector(low :: List(mod)).map(_.by)
      kept must contain(exactly("low", "mod"))
      // later honest put with fewer lines is not obsolete against the low-trust eval
      val honest = eval(2, 32, 3, "honest")
      EvalCacheSelector(honest :: EvalCacheSelector(low :: List(mod))).map(_.by) must contain(
        exactly("low", "honest", "mod"),
      )
    }
    "keep evicting between equally trusted evals" in {
      EvalCacheSelector(eval(5, 30, 2, "a") :: List(eval(1, 25, 2, "b"))).map(_.by) must_== List(
        "a",
      )
      EvalCacheSelector(eval(5, 30, 10, "a") :: List(eval(1, 25, 9999, "b")))
        .map(_.by) must_== List("a")
      EvalCacheSelector(eval(5, 30, 9999, "a") :: List(eval(1, 25, 1, "b"))).map(_.by) must_== List(
        "a",
      )
    }
  }

  "truncatePvs" should {
    "keep at most MAX_MULTI_PV pvs" in {
      val e = eval(7, 30, 1, "x").truncatePvs
      e.pvs.size must_== MAX_MULTI_PV
      e.pvs.toList.map(_.moves.value.head) must_== lines.take(5).map(pv(_).moves.value.head)
      e.pvs.toList.forall(_.moves.value.size <= MAX_PV_SIZE) must beTrue
    }
    "drop pvs repeating a first move" in {
      val e = eval(
        6,
        30,
        1,
        "x",
        List(lines(0), lines(0), lines(1), lines(0), lines(1), lines(2)),
      ).truncatePvs
      e.pvs.toList.map(_.moves.value.head) must_== List(lines(0), lines(1), lines(2)).map(
        pv(_).moves.value.head,
      )
      e.multiPv must_== 3
    }
  }
}
