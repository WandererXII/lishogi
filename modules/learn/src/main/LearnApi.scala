package lila.learn

import lila.db.dsl._
import lila.user.User

final class LearnApi(coll: Coll)(implicit ec: scala.concurrent.ExecutionContext) {

  import BSONHandlers._

  def get(user: User): Fu[LearnProgress] =
    coll.one[LearnProgress]($id(user.id)) dmap {
      _ | LearnProgress.empty(LearnProgress.Id(user.id))
    }

  // Applies all entries or none: None when a new stage would exceed the stage limit.
  // Compare-and-set on updatedAt, so a concurrent save or reset fails instead of being overwritten.
  private def update(user: User, scores: List[ScoreEntry]): Fu[Option[LearnProgress]] =
    coll.one[LearnProgress]($id(user.id)) flatMap { existing =>
      val prev = existing | LearnProgress.empty(LearnProgress.Id(user.id))
      scores.foldLeft(prev.some) { (acc, score) =>
        acc.filter(_ accepts score).map(_ withScore score)
      } match {
        case None                                                           => fuccess(none)
        case Some(next) if existing.isDefined && next.stages == prev.stages => fuccess(prev.some)
        case Some(next) =>
          val prog = next.copy(updatedAt =
            if (next.updatedAt isAfter prev.updatedAt) next.updatedAt
            else prev.updatedAt.plusMillis(1),
          )
          val write = existing match {
            case Some(e) =>
              coll.update
                .one($id(e.id) ++ $doc("updatedAt" -> e.updatedAt), prog)
                .flatMap { res =>
                  if (res.n > 0) funit
                  else fufail(s"Learn progress of ${user.id} changed concurrently")
                }
            case None => coll.insert.one(prog).void
          }
          write inject prog.some
      }
    }

  def setScore(user: User, score: ScoreEntry): Fu[Option[LearnProgress]] =
    update(user, List(score))

  def setScores(user: User, scores: List[ScoreEntry]): Fu[Option[LearnProgress]] =
    update(user, scores)

  def reset(user: User) =
    coll.delete.one($id(user.id)).void
}
