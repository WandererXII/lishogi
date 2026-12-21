package lila.shoginet

import org.specs2.mutable._

import shogi.format.forsyth.Sfen
import shogi.variant.Standard

import lila.analyse.Analysis
import lila.analyse.Info
import lila.tree.Eval
import lila.tree.Eval._

final class StudyStartPlyTest extends Specification {

  private val now = org.joda.time.DateTime.now

  // same expression as Analyser.study
  private def startPly(sfen: Option[Sfen]) =
    sfen.flatMap(_.toPosition(Standard)).fold(0)(_.startedAtPly)

  private val midSfen =
    Sfen("lnsgkgsnl/1r5b1/ppppppppp/9/9/9/PPPPPPPPP/1B5R1/LNSGKGSNL b - 37")

  "study startPly" should {
    "follow the SFEN step and side to move" in {
      startPly(None) must_== 0
      startPly(Standard.initialSfen.some) must_== 0
      startPly(midSfen.some) must_== 36
      startPly(
        Sfen("lnsgkgsnl/1r5b1/ppppppppp/9/9/9/PPPPPPPPP/1B5R1/LNSGKGSNL w - 1").some,
      ) must_== 1
      startPly(
        Sfen("lnsgkgsnl/1r5b1/ppppppppp/9/9/9/PPPPPPPPP/1B5R1/LNSGKGSNL w - 38").some,
      ) must_== 37
    }
  }

  "mid-game chapter analysis" should {
    def run(sp: Int) = {
      val game = Work.Game("chapter1", midSfen.some, "study1".some, Standard, "7g7f 3c3d")
      val analysis = Analysis(
        "chapter1",
        "study1".some,
        Set.empty,
        List(
          Info(sp + 1, Eval(Some(Cp(0)), None, None), Nil),
          Info(sp + 2, Eval(Some(Cp(1500)), None, None), List("8c8d")),
        ),
        sp,
        None,
        None,
        now,
      )
      VariationValidation(game, analysis)
    }

    "keep variations and advices with the SFEN start ply" in {
      val (a, errors) = run(startPly(midSfen.some))
      errors must beEmpty
      a.infos.map(_.variation) must_== List(Nil, List("8c8d"))
      a.advices.map(_.ply) must_== List(38)
    }
  }
}
