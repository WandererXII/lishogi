package lila.coordinate

import reactivemongo.api.bson._

import lila.db.dsl._
import lila.user.User

final class CoordinateApi(scoreColl: Coll)(implicit ec: scala.concurrent.ExecutionContext) {

  implicit private val scoreBSONHandler: BSONDocumentHandler[Score] = Macros.handler[Score]

  def getScore(userId: User.ID): Fu[Score] =
    scoreColl.byId[Score](userId) map (_ | Score(userId))

  def addScore(userId: User.ID, sente: Boolean, hits: Int): Funit =
    scoreColl.update
      .one(
        $id(userId),
        $push(
          $doc(
            "sente" -> BSONDocument(
              "$each"  -> (sente ?? List(BSONInteger(hits))),
              "$slice" -> -20,
            ),
            "gote" -> BSONDocument(
              "$each"  -> (!sente ?? List(BSONInteger(hits))),
              "$slice" -> -20,
            ),
          ),
        ),
        upsert = true,
      )
      .void
}
