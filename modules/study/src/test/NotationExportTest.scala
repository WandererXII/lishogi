package lila.study

import org.specs2.mutable._

import shogi.format.Glyph
import shogi.format.Glyphs
import shogi.variant

import lila.tree.Node.Comment
import lila.tree.Node.Comments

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

  "glyphs" should {
    val root     = NotationImport(kif, Nil).toOption.get.root
    val mainPath = Path(root.mainline.take(3).map(_.id))

    def comment(text: String) =
      Comment(Comment.Id.make, Comment.Text(text), Comment.Author.Unknown)

    def roundTrip(path: Path, glyphs: List[Glyph], comments: String*): RootOrNode = {
      val annotated = root.withChildren {
        _.updateAt(
          path,
          _.copy(
            glyphs = Glyphs.fromList(glyphs),
            comments = Comments(comments.toList.map(comment)),
          ),
        )
      }.get
      val out = shogi.format.kif
        .Kif(
          NotationDump.toMoves(annotated, variant.Standard)(flags(clocks = false)).toList,
          None,
          variant.Standard,
        )
        .toString
      NotationImport(out, Nil).toOption.flatMap(_.root.nodeAt(path)).get
    }

    def texts(node: RootOrNode) = node.comments.value.map(_.text.value)

    "survive" in {
      forall(
        Glyph.MoveOrDropAssessment.all ::: Glyph.PositionAssessment.all ::: Glyph.Observation.all,
      ) { glyph =>
        val node = roundTrip(mainPath, List(glyph))
        node.glyphs.toList must_== List(glyph)
        texts(node) must_== Nil
      }
    }
    "survive together with comments" in {
      val glyphs = List(
        Glyph.MoveOrDropAssessment.interesting,
        Glyph.PositionAssessment.senteQuiteBetter,
        Glyph.Observation.novelty,
        Glyph.Observation.attack,
      )
      val node = roundTrip(mainPath, glyphs, "one", "two")
      node.glyphs.toList must_== glyphs
      texts(node) must_== List("one", "two")
    }
    "survive in variations" in {
      val path   = mainPath.parent + root.nodeAt(mainPath.parent).get.children.variations.head
      val glyphs = List(Glyph.PositionAssessment.goteMuchBetter)
      val node   = roundTrip(path, glyphs, "one")
      node.glyphs.toList must_== glyphs
      texts(node) must_== List("one")
    }
    "not swallow comments named like a glyph" in {
      val glyphs = List(Glyph.MoveOrDropAssessment.good, Glyph.Observation.attack)
      forall(
        List(
          List("Good move/drop", "Attack"),
          List("Attack", "Zugzwang"),
          List("Equal position", "Novelty"),
          List("one\nNovelty"),
        ),
      ) { comments =>
        val node = roundTrip(mainPath, glyphs, comments: _*)
        node.glyphs.toList must_== glyphs
        texts(node) must_== comments.flatMap(_.split('\n'))
      }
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
