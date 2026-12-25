package lila.study

import org.specs2.mutable.Specification
import reactivemongo.api.bson._

import shogi.format.Glyph
import shogi.format.Glyphs
import shogi.variant.Standard

import lila.db.dsl._

class GlyphsBSONTest extends Specification {

  import BSONHandlers._
  import Glyph.MoveOrDropAssessment

  private val retired =
    (MoveOrDropAssessment.all ::: Glyph.PositionAssessment.all ::: Glyph.Observation.all)
      .filterNot(StudyGlyph.all.contains)
      .map(_.id)

  private def read(ids: List[Int]) = GlyphsBSONHandler.readTry(BSONArray(ids.map(BSONInteger(_))))

  "glyphs from the db" should {
    "keep the current ones" in {
      StudyGlyph.all.map(_.id) must_== List(1, 2, 3, 4, 5, 6)
      StudyGlyph.all.forall { g =>
        read(List(g.id)).toOption.contains(Glyphs.fromList(List(g)))
      } must beTrue
    }
    "drop retired and unknown ones" in {
      retired must haveSize(18)
      read(retired) must beSuccessfulTry(Glyphs.empty)
      read(List(9999)) must beSuccessfulTry(Glyphs.empty)
      read(retired ::: List(MoveOrDropAssessment.good.id)) must beSuccessfulTry(
        Glyphs.fromList(List(MoveOrDropAssessment.good)),
      )
    }
    "not break reading a node" in {
      val node = AnaUsi
        .node(Node.Root.default(Standard), shogi.format.usi.Usi("7g7f").get, Standard)
        .toOption
        .get
      val doc = writeNode(node) ++ $doc(Node.BSONFields.glyphs -> retired)
      readNode(doc, node.id) must beSome(node)
    }
  }
}
