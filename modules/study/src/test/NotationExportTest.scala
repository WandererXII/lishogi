package lila.study

import org.specs2.mutable._

import shogi.variant

class NotationExportTest extends Specification {

  val kif = """手合割：平手
先手：a
後手：b
手数----指手---------消費時間--
   1 ７六歩(77)   ( 0:05/00:00:05)
   2 ３四歩(33)   ( 0:07/00:00:07)
   3 ２六歩(27)   ( 1:10/00:01:15)
   4 ８四歩(83)   ( 0:01/00:00:08)

変化：3手
   3 ６六歩(67)   ( 0:20/00:00:25)
   4 ８四歩(83)   ( 0:02/00:00:09)
"""

  def flags(clocks: Boolean, csa: Boolean = false) =
    NotationDump.WithFlags(csa, comments = true, variations = true, shiftJis = false, clocks)

  def moves(clocks: Boolean) = {
    val res = NotationImport(kif, Nil).toOption.get
    NotationDump.toMoves(res.root, res.variant)(flags(clocks))
  }

  "move times" should {
    "survive" in {
      moves(true).map(m => (m.secondsSpent, m.secondsTotal)) must_== Vector(
        (Some(5), Some(5)),
        (Some(7), Some(7)),
        (Some(70), Some(75)),
        (Some(1), Some(8)),
      )
      moves(true)(2).variations.head.map(m => (m.secondsSpent, m.secondsTotal)) must_== List(
        (Some(20), Some(25)),
        (Some(2), Some(9)),
      )
      val out = shogi.format.kif
        .Kif(
          moves(true).toList,
          None,
          variant.Standard,
          shogi.format.Initial.empty,
          shogi.format.Tags.empty,
        )
        .toString
      val again = NotationImport(out, Nil).toOption.get.root
      again.mainline.map(_.clock) must_== NotationImport(kif, Nil).toOption.get.root.mainline
        .map(_.clock)
    }
    "be omitted" in {
      moves(false).forall(m => m.secondsSpent.isEmpty && m.secondsTotal.isEmpty) must beTrue
    }
  }

  "import form" should {
    val base = Map(
      "name"     -> "My name",
      "mode"     -> "normal",
      "initial"  -> "false",
      "sticky"   -> "true",
      "notation" -> kif,
    )
    def isDefault(extra: (String, String)*) =
      StudyForm.importNotation.form.bind(base ++ extra).get.toChapterDatas.map(_.isDefaultName)
    "keep the flag" in {
      isDefault("isDefaultName" -> "false") must_== List(false)
      isDefault("isDefaultName" -> "true") must_== List(true)
      isDefault() must_== List(true)
    }
  }
}
