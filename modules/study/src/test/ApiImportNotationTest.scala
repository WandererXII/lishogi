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

  "API notation import" should {
    "accept valid KIF" in {
      NotationImport(kif, Nil).isValid must beTrue
    }
    "reject invalid notation" in {
      NotationImport("this is not a notation", Nil).isValid must beFalse
      NotationImport("", Nil).isValid must beFalse
    }
    "split multiple games, capped at the study chapter limit" in {
      val games = (1 to 3).map(_ => kif).mkString("\n\n")
      MultiNotation.split(games, max = Study.maxChapters).value must_== List(kif, kif, kif)
      MultiNotation.split(games, max = 2).value.size must_== 2
    }
  }
}
