package lila.lobby

import scala.concurrent.duration._

import shogi.Mode
import shogi.Position

import lila.game.Game
import lila.game.Player
import lila.lobby.actorApi.JoinHook
import lila.lobby.actorApi.JoinSeek
import lila.socket.Socket.Sri
import lila.user.User

final private class Biter(
    userRepo: lila.user.UserRepo,
    gameRepo: lila.game.GameRepo,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    idGenerator: lila.game.IdGenerator,
) {

  def apply(hook: Hook, sri: Sri, user: Option[LobbyUser]): Fu[JoinHook] =
    if (canJoin(hook, user)) join(hook, sri, user)
    else fufail(s"$user cannot bite hook $hook")

  def apply(seek: Seek, user: LobbyUser): Fu[JoinSeek] =
    if (canJoin(seek, user)) join(seek, user)
    else fufail(s"$user cannot join seek $seek")

  private def join(hook: Hook, sri: Sri, lobbyUserOption: Option[LobbyUser]): Fu[JoinHook] =
    for {
      userOption   <- lobbyUserOption.map(_.id).fold(fuccess(none[User]))(enabledUser(_) map some)
      ownerOption  <- hook.userId.fold(fuccess(none[User]))(enabledUser(_) map some)
      creatorColor <- assignCreatorColor(ownerOption, userOption, hook.realColor)
      game <- makeGame(
        hook,
        senteUser = creatorColor.fold(ownerOption, userOption),
        goteUser = creatorColor.fold(userOption, ownerOption),
      ).withUniqueId
      _ <- gameRepo insertDenormalized game
    } yield {
      if (hook.realColor == Color.Random) randomColorGameIds put game.id
      lila.mon.lobby.hook.join.increment()
      JoinHook(sri, hook, game, creatorColor)
    }

  private def join(seek: Seek, lobbyUser: LobbyUser): Fu[JoinSeek] =
    for {
      user         <- enabledUser(lobbyUser.id)
      owner        <- enabledUser(seek.user.id)
      creatorColor <- assignCreatorColor(owner.some, user.some, seek.realColor)
      game <- makeGame(
        seek,
        senteUser = creatorColor.fold(owner.some, user.some),
        goteUser = creatorColor.fold(user.some, owner.some),
      ).withUniqueId
      _ <- gameRepo insertDenormalized game
    } yield {
      lila.mon.lobby.seek.join.increment()
      JoinSeek(user.id, seek, game, creatorColor)
    }

  // hook games whose colours came from userRepo.firstGetsSente, so an abort can undo it;
  // a realtime game can only be aborted in its first minutes
  private val randomColorGameIds = new lila.memo.ExpireSetMemo(1 hour)

  def hadRandomColors(hookGameId: Game.ID): Boolean = randomColorGameIds get hookGameId

  // a closed account can't start a lobby game
  private def enabledUser(id: User.ID): Fu[User] =
    userRepo enabledById id orFail s"No such enabled user: $id"

  private def assignCreatorColor(
      creatorUser: Option[User],
      joinerUser: Option[User],
      color: Color,
  ): Fu[shogi.Color] =
    color match {
      case Color.Random =>
        userRepo.firstGetsSente(
          creatorUser.map(_.id),
          joinerUser.map(_.id),
        ) map shogi.Color.fromSente
      case Color.Sente => fuccess(shogi.Sente)
      case Color.Gote  => fuccess(shogi.Gote)
    }

  private def makeGame(hook: Hook, senteUser: Option[User], goteUser: Option[User]) = {
    val position = Position(hook.handicapSfen, hook.realVariant)
    val clock    = hook.clock.toClock(position.color)
    val perfType = lila.rating.PerfType.from(hook.realVariant, hasClock = true)
    Game
      .make(
        position = position,
        clock = clock.some,
        initialSfen = hook.handicapSfen,
        sentePlayer = Player.make(shogi.Sente, senteUser, perfType),
        gotePlayer = Player.make(shogi.Gote, goteUser, perfType),
        mode = if (hook.handicapSfen.isDefined) Mode.Casual else hook.realMode,
        proMode = false,
        source = lila.game.Source.Lobby,
        notationImport = None,
      )
      .start
  }

  private def makeGame(seek: Seek, senteUser: Option[User], goteUser: Option[User]) = {
    val perfType = lila.rating.PerfType.from(seek.realVariant, hasClock = false)
    Game
      .make(
        position = Position(seek.handicapSfen, seek.realVariant),
        initialSfen = seek.handicapSfen,
        sentePlayer = Player.make(shogi.Sente, senteUser, perfType),
        gotePlayer = Player.make(shogi.Gote, goteUser, perfType),
        mode = if (seek.handicapSfen.isDefined) Mode.Casual else seek.realMode,
        proMode = false,
        source = lila.game.Source.Lobby,
        daysPerTurn = seek.daysPerTurn,
        notationImport = None,
      )
      .start
  }

  // HOOKS

  def canSee(hook: Hook, user: Option[LobbyUser]): Boolean =
    user.fold(true) { u =>
      u.lame == hook.lame &&
      !hook.userId.??(u.blocking.contains) &&
      !hook.user.??(_.blocking).contains(u.id)
    }

  def canSee(hook: Hook, member: LobbySocket.Member): Boolean =
    hook.sri == member.sri || canSee(hook, member.user)

  def canJoin(hook: Hook, user: Option[LobbyUser]): Boolean =
    canSee(hook, user) && (user.isDefined || !hook.isAuth) && user.fold(true) { u =>
      !hook.userId.contains(u.id) &&
      hook.realRatingRange.fold(true) { range =>
        range.contains(u.ratingAt(hook.perfType))
      }
    }

  // do not auto join users with anons
  def canAutoJoin(hook: Hook, user: Option[LobbyUser]): Boolean =
    user.isDefined == hook.isAuth && canJoin(hook, user)

  // SEEKS

  def canSee(seek: Seek, user: LobbyUser): Boolean =
    seek.user.id == user.id || ((seek.realMode.casual || user.lame == seek.user.lame) &&
      !(user.blocking contains seek.user.id) &&
      !(seek.user.blocking contains user.id))

  def canJoin(seek: Seek, user: LobbyUser): Boolean =
    seek.user.id != user.id && canSee(seek, user) && seek.realRatingRange.fold(true) { range =>
      range.contains(user.ratingAt(seek.perfType))
    }

}
