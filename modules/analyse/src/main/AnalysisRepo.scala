package lila.analyse

import shogi.format.forsyth.Sfen
import shogi.variant.Variant

import lila.db.dsl._
import lila.game.Game

final class AnalysisRepo(coll: Coll)(implicit ec: scala.concurrent.ExecutionContext) {

  import Analysis.analysisBSONHandler

  type ID = String

  // false if an analysis with the same id is already stored (kept as is)
  def save(analysis: Analysis): Fu[Boolean] =
    coll.insert.one(analysis) inject true recover lila.db.recoverDuplicateKey(_ => false)

  def byId(id: ID, variant: Variant, initialSfen: Option[Sfen]): Fu[Option[Analysis]] =
    byIdWithoutDefault(id).dmap(_.map(_.withDefaultStartEval(variant, initialSfen)))

  def byGame(game: Game): Fu[Option[Analysis]] =
    game.metadata.analysed ?? byId(game.id, game.variant, game.initialSfen)

  def byGames(games: Seq[Game]): Fu[Seq[Option[Analysis]]] =
    coll.optionsByOrderedIds[Analysis, Analysis.ID](games.map(_.id))(_.id) map {
      _.zip(games) map { case (analysis, game) => analysis.map(_ withDefaultStartEval game) }
    }

  private[analyse] def byIdWithoutDefault(id: ID): Fu[Option[Analysis]] = coll.byId[Analysis](id)

  def remove(id: String) = coll.delete one $id(id)

  def exists(id: String) = coll exists $id(id)
}
