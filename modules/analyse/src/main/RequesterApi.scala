package lila.analyse

import org.joda.time._

import lila.db.dsl._
import lila.user.User

final class RequesterApi(coll: Coll)(implicit ec: scala.concurrent.ExecutionContext) {

  private val formatter = format.DateTimeFormat.forPattern("yyyy-MM-dd")

  private def today = formatter.print(DateTime.now)

  def tryAdd(userId: User.ID, max: Int): Fu[Boolean] = {
    val day = today
    coll
      .findAndUpdateEasy[Bdoc](
        $id(userId),
        $inc("total" -> 1) ++ $inc(day -> 1),
        fetchNewObject = true,
        upsert = true,
      )
      .flatMap { doc =>
        if (doc.flatMap(_.getAsOpt[Int](day)).exists(_ > max))
          coll.update.one($id(userId), $inc("total" -> -1) ++ $inc(day -> -1)) inject false
        else fuTrue
      }
  }
}
