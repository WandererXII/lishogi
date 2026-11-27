package lila.activity

import scala.concurrent.duration._

import lila.common.Day
import lila.db.dsl._
import lila.db.ignoreDuplicateKey
import lila.game.Game
import lila.study.Study
import lila.user.User

final class ActivityWriteApi(
    coll: Coll,
    studyApi: lila.study.StudyApi,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    system: akka.actor.ActorSystem,
) {

  import BSONHandlers._
  import activities._
  import model._

  private val sequencer =
    new lila.hub.DuctSequencers(
      maxSize = 256,
      expiration = 1 minute,
      timeout = 10 seconds,
      name = "activity.write",
    )

  def game(game: Game): Funit =
    (!game.isUnlimited) ?? game.userIds.distinct
      .flatMap { userId =>
        game.playerByUserId(userId) map { player =>
          updateToday(userId) { a =>
            if (game.hasClock)
              a.copy(
                games = a.games.orDefault
                  .add(game.perfType, Score.make(game wonBy player.color, RatingProg make player))
                  .some,
              )
            else
              a.copy(
                corres = a.corres.orDefault.add(GameId(game.id), moved = false, ended = true).some,
              )
          }
        }
      }
      .sequenceFu
      .void

  def forumPost(post: lila.forum.Post): Funit =
    (!post.troll && !post.isTeam) ?? post.userId.filter(User.lishogiId !=) ?? { userId =>
      updateToday(userId) { a =>
        a.copy(
          posts = (~a.posts + PostId(post.id)).some,
        )
      }
    }

  def puzzle(res: lila.puzzle.Puzzle.UserResult): Funit =
    updateToday(res.userId) { a =>
      a.copy(
        puzzles = (~a.puzzles + Score.make(
          res = res.result.win.some,
          rp = RatingProg(Rating(res.rating._1), Rating(res.rating._2)).some,
        )).some,
      )
    }

  def storm(userId: User.ID, score: Int): Funit =
    updateToday(userId) { a =>
      a.copy(
        storm = (~a.storm + score).some,
      )
    }

  def simul(simul: lila.simul.Simul) =
    simulParticipant(simul, simul.hostId) >>
      simul.pairings.map(_.player.user).map { simulParticipant(simul, _) }.sequenceFu.void

  private def simulParticipant(simul: lila.simul.Simul, userId: String) =
    updateToday(userId) { a =>
      a.copy(simuls = (~a.simuls + SimulId(simul.id)).some)
    }

  def corresMove(gameId: Game.ID, userId: User.ID) =
    updateToday(userId) { a =>
      a.copy(corres = ((~a.corres).add(GameId(gameId), moved = true, ended = false)).some)
    }

  def plan(userId: User.ID, months: Int) =
    updateToday(userId) { a =>
      a.copy(patron = (Patron(months)).some)
    }

  def follow(from: User.ID, to: User.ID) =
    updateToday(from) { a =>
      a.copy(follows = (~a.follows addOut to).some)
    } >>
      updateToday(to) { a =>
        a.copy(follows = (~a.follows addIn from).some)
      }

  def unfollow(from: User.ID, to: User.ID): Funit =
    updateAll(to, "f.i.ids", from)(_ removeIn from) >>
      updateAll(from, "f.o.ids", to)(_ removeOut to)

  def unfollowAll(from: User, following: Set[User.ID]) =
    coll.distinctEasy[User.ID, Set](
      "f.o.ids",
      byUser(from.id),
    ) flatMap { extra =>
      val all = following ++ extra
      all.nonEmpty.?? {
        logger.info(s"${from.id} unfollow ${all.size} users")
        all
          .map { userId => updateAll(userId, "f.i.ids", from.id)(_ removeIn from.id) }
          .sequenceFu
          .void
      }
    }

  private def updateAll(userId: User.ID, field: String, id: User.ID)(f: Follows => Follows): Funit =
    sequencer(userId) {
      coll.list[Activity](byUser(userId) ++ $doc(field -> id)) flatMap {
        _.map { a =>
          val updated = a.copy(follows = a.follows.map(f).filterNot(_.isEmpty))
          coll.update.one($id(updated.id), updated).void
        }.sequenceFu.void
      }
    }

  def study(id: Study.Id) =
    studyApi byId id flatMap {
      _.filter(_.isPublic) ?? { s =>
        updateToday(s.ownerId) { a =>
          a.copy(studies = (~a.studies + s.id).some)
        }
      }
    }

  def team(id: String, userId: User.ID) =
    updateToday(userId) { a =>
      a.copy(teams = (~a.teams + id).some)
    }

  def streamStart(userId: User.ID) =
    updateToday(userId) { _.copy(stream = true) }

  def erase(user: User) = sequencer(user.id) { coll.delete.one(byUser(user.id)).void }

  private def getToday(userId: User.ID): Fu[Option[Activity]] =
    coll.one[Activity](byUser(userId) ++ $doc(ActivityFields.day -> Day.today.value))
  private def getOrCreateToday(userId: User.ID): Fu[Activity] =
    getToday(userId) map { _ | Activity.make(userId) }
  private def updateToday(userId: User.ID)(f: Activity => Activity): Funit =
    sequencer(userId) {
      getOrCreateToday(userId) flatMap { old =>
        val updated = f(old)
        coll.update.one($id(updated.id), updated, upsert = true).void.recover(ignoreDuplicateKey)
      }
    }
}
