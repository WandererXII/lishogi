package lila.tournament

import akka.stream.scaladsl._
import org.joda.time.DateTime
import reactivemongo.akkastream.cursorProducer
import reactivemongo.api._
import reactivemongo.api.bson._

import lila.db.dsl._

final private class LeaderboardIndexer(
    tournamentRepo: TournamentRepo,
    pairingRepo: PairingRepo,
    arrangementRepo: ArrangementRepo,
    playerRepo: PlayerRepo,
    leaderboardRepo: LeaderboardRepo,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    mat: akka.stream.Materializer,
) {

  import BSONHandlers._
  import LeaderboardApi._

  def generateAll: Funit =
    leaderboardRepo.coll.delete.one($empty) >>
      tournamentRepo.coll
        .find(tournamentRepo.finishedSelect)
        .sort($sort desc "startsAt")
        .cursor[Tournament](ReadPreference.secondaryPreferred)
        .documentSource()
        .via(lila.common.LilaStream.logRate[Tournament]("leaderboard index tour")(logger))
        .mapAsyncUnordered(1)(tour => generateTourEntries(tour, tour.finishesAt))
        .mapConcat(identity)
        .via(lila.common.LilaStream.logRate[Entry]("leaderboard index entries")(logger))
        .grouped(500)
        .mapAsyncUnordered(1)(saveEntries)
        .toMat(Sink.ignore)(Keep.right)
        .run()
        .void

  // re-indexing (e.g. after a cheater is removed) keeps the date of the first indexing
  def indexOne(tour: Tournament): Funit =
    leaderboardRepo.coll
      .primitiveOne[DateTime]($doc("t" -> tour.id), "d")
      .flatMap { prevDate =>
        leaderboardRepo.coll.delete.one($doc("t" -> tour.id)) >>
          generateTourEntries(tour, prevDate | DateTime.now) flatMap saveEntries
      }

  private def saveEntries(entries: Seq[Entry]): Funit =
    entries.nonEmpty ?? leaderboardRepo.coll.insert
      .many(
        entries.flatMap(BSONHandlers.leaderboardEntryHandler.writeOpt),
      )
      .void

  private def generateTourEntries(tour: Tournament, finishedAt: DateTime): Fu[List[Entry]] =
    for {
      nbGames <-
        if (tour.isArena) pairingRepo.countByTourIdAndUserIds(tour.id)
        else arrangementRepo.countByTourIdAndUserIds(tour.id)
      players <- playerRepo.bestByTourWithRank(tour.id, nb = 9000, skip = 0)
    } yield players.filterNot(_.player.kicked).flatMap { case RankedPlayer(rank, player) =>
      nbGames get player.userId map { nb =>
        Entry(
          id = player._id,
          tourId = tour.id,
          userId = player.userId,
          nbGames = nb,
          score = player.score,
          rank = rank,
          rankRatio = Ratio(if (tour.nbPlayers > 0) rank.toDouble / tour.nbPlayers else 0),
          freq = tour.schedule.map(_.freq),
          speed = tour.schedule.map(_.speed),
          perf = tour.perfType,
          date = finishedAt,
        )
      }
    }
}
