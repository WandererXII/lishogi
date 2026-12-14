package lila.analyse

import org.specs2.mutable._

import lila.tree.Eval
import lila.tree.Eval._

final class EmptyInfoAdviceTest extends Specification {

  private val now = org.joda.time.DateTime.now

  private def ana(infos: List[Info]) =
    Analysis("abcdefgh", None, Set.empty, infos, 0, None, None, now)

  private def cp(c: Int)   = Eval(Some(Cp(c)), None, None)
  private def mate(m: Int) = Eval(None, Some(Mate(m)), None)

  "mate created" should {
    "no judgement after empty info" in {
      val a = ana(List(Info(1, cp(-5000)), Info(2, Eval.empty), Info(3, mate(-5), List("7g7f"))))
      a.advices must beEmpty
    }
    "judged against real eval" in {
      val a = ana(List(Info(1, cp(-5000)), Info(2, cp(-4500)), Info(3, mate(-5), List("7g7f"))))
      a.advices.map(_.judgment) must_== List(Advice.Judgement.Inaccuracy)
    }
  }

  "mate lost" should {
    "no judgement when next info is empty" in {
      val a = ana(List(Info(1, cp(0)), Info(2, mate(3)), Info(3, Eval.empty, List("7g7f"))))
      a.advices must beEmpty
    }
    "mate lost to being mated is still a blunder" in {
      val a = ana(List(Info(1, cp(0)), Info(2, mate(3)), Info(3, mate(-2), List("7g7f"))))
      a.advices.map(_.judgment) must_== List(Advice.Judgement.Blunder)
    }
    "mate lost to winning cp" in {
      val a = ana(List(Info(1, cp(0)), Info(2, mate(3)), Info(3, cp(4500), List("7g7f"))))
      a.advices.map(_.judgment) must_== List(Advice.Judgement.Inaccuracy)
    }
  }

  "cp advice" should {
    "none with empty prev" in {
      ana(List(Info(1, Eval.empty), Info(2, cp(-3000), List("7g7f")))).advices must beEmpty
    }
  }
}
