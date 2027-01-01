package lila.study

import org.specs2.mutable._

class ApiImportNotationTest extends Specification {

  val kif = """手合割：平手
先手：a
後手：b
手数----指手---------消費時間--
   1 ７六歩(77)   ( 0:05/00:00:05)
   2 ３四歩(33)   ( 0:07/00:00:07)
"""

  // Same predicate as StudyApi.importNotationsApi: parseable and has moves
  def importable(notation: String) =
    NotationImport(notation, Nil).toOption.exists(_.root.children.nodes.nonEmpty)

  "API notation import" should {
    "accept valid KIF" in {
      importable(kif) must beTrue
    }
    "reject invalid notation" in {
      importable("this is not a notation") must beFalse
      importable("") must beFalse
    }
    "split multiple games, capped at the study chapter limit" in {
      val games = (1 to 3).map(_ => kif).mkString("\n\n")
      val split = MultiNotation.split(games, max = Study.maxChapters).value
      split.size must_== 3
      split.forall(_.startsWith("手合割:平手")) must beTrue
      split.distinct.size must_== 1
      MultiNotation.split(games, max = 2).value.size must_== 2
    }
    "split colon-free CSA records on blank lines" in {
      val csa = "PI\n+\n+7776FU\n-3334FU"
      val split =
        MultiNotation.split(List(csa, csa).mkString("\n\n"), max = Study.maxChapters).value
      split must_== List(csa, csa)
      split.forall(importable) must beTrue
    }
  }
}
