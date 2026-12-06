package lila.analyse

import lila.db.dsl._
import lila.game.Game

final class AnalysisRepo(coll: Coll)(implicit ec: scala.concurrent.ExecutionContext) {

  import Analysis.analysisBSONHandler

  type ID = String

  // false if an analysis with the same id is already stored (kept as is)
  def save(analysis: Analysis): Fu[Boolean] =
    coll.insert.one(analysis) inject true recover lila.db.recoverDuplicateKey(_ => false)

  def byId(id: ID): Fu[Option[Analysis]] = coll.byId[Analysis](id)

  def byGame(game: Game): Fu[Option[Analysis]] =
    game.metadata.analysed ?? byId(game.id)

  def byIds(ids: Seq[ID]): Fu[Seq[Option[Analysis]]] =
    coll.optionsByOrderedIds[Analysis, Analysis.ID](ids)(_.id)

  def remove(id: String) = coll.delete one $id(id)

  def exists(id: String) = coll exists $id(id)
}
