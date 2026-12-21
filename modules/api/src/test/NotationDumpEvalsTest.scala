package lila.api

import org.joda.time.DateTime
import org.specs2.mutable.Specification

import shogi.format.Initial
import shogi.format.NotationStep
import shogi.format.kif.Kif
import shogi.format.usi.Usi

import lila.analyse.Analysis
import lila.analyse.Info
import lila.tree.Eval

class NotationDumpEvalsTest extends Specification {

  val usis = List("7g7f", "3c3d", "2g2f", "8c8d").flatMap(Usi.apply)
  val steps = usis.zipWithIndex.map { case (u, i) =>
    NotationStep(i + 1, Usi.WithRole(u, shogi.Pawn: shogi.Role))
  }
  val kif = Kif(steps, None, shogi.variant.Standard, Initial.empty, shogi.format.Tags.empty)

  def analysis(startPly: Int) =
    Analysis(
      id = "abcdefgh",
      studyId = None,
      postGameStudies = Set.empty,
      infos =
        (1 to 4).toList.map(i => Info(startPly + i, Eval(Some(Eval.Cp(i * 100)), None, None))),
      startPly = startPly,
      uid = None,
      by = None,
      date = DateTime.now,
    )

  val dumper = new NotationDump(null, null, null)(scala.concurrent.ExecutionContext.global)

  def dump(startPly: Int) =
    dumper.addEvals(kif, analysis(startPly)).steps.map(_.comments)

  val expected = (1 to 4).toList.map(i => List(s"[%eval ${i}.0]"))

  "addEvals" should {
    "standard game" in { dump(0) must_== expected }
    "handicap game (startPly 1)" in { dump(1) must_== expected }
    "mid-game sfen (startPly 36)" in { dump(36) must_== expected }
  }
}
