package lila.study

import shogi.format.Glyph

object StudyGlyph {

  import Glyph.MoveOrDropAssessment._

  val all: List[Glyph] = List(good, mistake, brillant, blunder, interesting, dubious)

  private val byId: Map[Int, Glyph] = all.map(g => g.id -> g).toMap

  // None for the retired glyphs, which old chapters still have in the db
  def find(id: Int): Option[Glyph] = byId get id
}
