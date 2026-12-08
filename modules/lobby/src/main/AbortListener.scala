package lila.lobby

import lila.game.Pov

final private class AbortListener(
    userRepo: lila.user.UserRepo,
    relationApi: lila.relation.RelationApi,
    seekApi: SeekApi,
    biter: Biter,
    lobbyTrouper: LobbyTrouper,
)(implicit ec: scala.concurrent.ExecutionContext) {

  // pov.player is the aborter, or the player who didn't make their first move
  def apply(pov: Pov): Funit =
    pov.game.fromLobby ?? {
      // before the seek comes back, so it isn't auto-matched with the aborter again
      lobbyTrouper.registerAbortedGame(pov.game)
      (pov.game.isCorrespondence ?? seekApi.findArchived(pov.gameId)) flatMap { seek =>
        val randomColors = seek.fold(biter.hadRandomColors(pov.gameId))(_.realColor == Color.Random)
        if (randomColors) cancelColorIncrement(pov)
        seek ?? recreateSeek(pov)
      }
    }

  private def cancelColorIncrement(pov: Pov): Unit =
    pov.game.userIds match {
      case List(u1, u2) =>
        userRepo.incColor(u1, -1)
        userRepo.incColor(u2, 1)
      case _ =>
    }

  private def recreateSeek(pov: Pov)(seek: Seek): Funit =
    pov.player.userId ?? { aborterId =>
      (seek.user.id != aborterId) ?? {
        ownerNow(seek) map {
          _ foreach { owner =>
            lobbyTrouper ! actorApi.AddSeek(Seek.renew(seek, owner))
          }
        }
      }
    }

  private def ownerNow(seek: Seek): Fu[Option[LobbyUser]] =
    userRepo byId seek.user.id flatMap {
      _.filter(u => u.enabled && !u.lame) ?? { u =>
        relationApi.fetchBlocking(u.id) map { blocking =>
          LobbyUser.make(u, blocking).some
        }
      }
    }
}
