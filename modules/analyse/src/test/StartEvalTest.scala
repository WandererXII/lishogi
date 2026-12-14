package lila.analyse

import org.specs2.mutable._

import shogi.Gote
import shogi.Sente

import lila.tree.Eval
import lila.tree.Eval._

final class StartEvalTest extends Specification {

  private val now = org.joda.time.DateTime.now

  private def ana(startPly: Int, infos: List[Info], startEval: Option[Eval]) =
    Analysis("abcdefgh", None, Set.empty, infos, startPly, None, None, now, startEval)

  private def cp(c: Int) = Eval(Some(Cp(c)), None, None)

  // handicap: gote (uwate) moves first, eval flat at +1500 for sente
  private val handicapInfos = List(
    Info(2, cp(1500), List("3c3d")),
    Info(3, cp(1500)),
    Info(4, cp(1500)),
  )

  "handicap start" should {
    "old analysis without start eval: no first move judgement or loss" in {
      val a = ana(1, handicapInfos, None)
      a.advices must beEmpty
      a.infoAdvices.size must_== 3
      // only the move 4 diff counts
      Accuracy.diffsList(Accuracy.PovLike(Gote, Gote, 1), a) must_== List(0)
    }
    "with stored start eval: flat eval gives nothing" in {
      val a = ana(1, handicapInfos, Some(cp(1500)))
      a.advices must beEmpty
      Accuracy.mean(Accuracy.PovLike(Gote, Gote, 1), a) must beSome(0)
    }
    "with stored start eval: real drop is judged" in {
      val a = ana(1, handicapInfos, Some(cp(-500)))
      a.advices.map(_.ply) must_== List(2)
      Accuracy.mean(Accuracy.PovLike(Gote, Gote, 1), a) must beSome(1000)
    }
  }

  "mid-game sfen start" should {
    val infos = List(Info(37, cp(800), List("7g7f")), Info(38, cp(800)))
    "with start eval, flat" in {
      val a = ana(36, infos, Some(cp(800)))
      a.advices must beEmpty
      Accuracy.mean(Accuracy.PovLike(Sente, Sente, 36), a) must beSome(0)
    }
    "without start eval" in {
      val a = ana(36, infos, None)
      a.advices must beEmpty
      Accuracy.mean(Accuracy.PovLike(Sente, Sente, 36), a) must beNone
    }
  }

  "standard start" should {
    val infos = List(Info(1, cp(-1000), List("7g7f")), Info(2, cp(-1000)))
    "old analysis falls back to initial eval" in {
      val a = ana(0, infos, None).withDefaultStartEval(shogi.variant.Standard, None)
      a.advices.map(_.ply) must_== List(1)
      Accuracy.mean(Accuracy.PovLike(Sente, Sente, 0), a) must beSome(1050)
    }
    "explicit standard initial sfen also falls back" in {
      val a = ana(0, infos, None)
        .withDefaultStartEval(shogi.variant.Standard, shogi.variant.Standard.initialSfen.some)
      a.startEval must beSome(Eval.initial)
    }
    "stored start eval is kept by the fallback" in {
      val a = ana(0, infos, Some(cp(-1000))).withDefaultStartEval(shogi.variant.Standard, None)
      a.startEval must beSome(cp(-1000))
    }
    "stored start eval is used" in {
      val a = ana(0, infos, Some(cp(-1000)))
      a.advices must beEmpty
    }
  }

  "custom start at ply 0 without start eval" should {
    val infos = List(Info(1, cp(-2000), List("7g7f")), Info(2, cp(-2000)))
    val sfen  = shogi.format.forsyth.Sfen("4k4/9/9/9/9/9/9/9/4K4 b G 1")
    "no assumed eval: no judgement, no first move loss" in {
      val a = ana(0, infos, None).withDefaultStartEval(shogi.variant.Standard, sfen.some)
      a.startInfo must beNone
      a.advices must beEmpty
      Accuracy.mean(Accuracy.PovLike(Sente, Sente, 0), a) must beNone
    }
    "minishogi and kyotoshogi starts get no assumed eval" in {
      ana(0, infos, None).withDefaultStartEval(shogi.variant.Minishogi, None).startInfo must beNone
      ana(0, infos, None).withDefaultStartEval(shogi.variant.Kyotoshogi, None).startInfo must beNone
    }
  }

  "bson" should {
    "round trip start eval and stay compatible" in {
      val h = Analysis.analysisBSONHandler
      val a = ana(1, handicapInfos, Some(cp(1500)))
      h.readTry(h.writeTry(a).get).get.startEval must beSome(cp(1500))
      val b   = ana(1, handicapInfos, None)
      val doc = h.writeTry(b).get
      doc.contains("se") must beFalse
      h.readTry(doc).get.startEval must beNone
    }
  }
}
