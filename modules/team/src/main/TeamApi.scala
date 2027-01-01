package lila.team

import scala.util.Try
import scala.util.chaining._

import play.api.libs.json.JsSuccess
import play.api.libs.json.Json
import play.api.libs.json.Reads

import reactivemongo.api.Cursor
import reactivemongo.api.ReadPreference

import lila.common.Bus
import lila.common.LilaTime
import lila.db.dsl._
import lila.hub.LightTeam
import lila.hub.actorApi.team.CreateTeam
import lila.hub.actorApi.team.JoinTeam
import lila.hub.actorApi.team.KickFromTeam
import lila.hub.actorApi.timeline.Propagate
import lila.hub.actorApi.timeline.TeamCreate
import lila.hub.actorApi.timeline.TeamJoin
import lila.memo.CacheApi._
import lila.mod.ModlogApi
import lila.security.Granter
import lila.team.actorApi._
import lila.user.User
import lila.user.UserRepo

final class TeamApi(
    teamRepo: TeamRepo,
    memberRepo: MemberRepo,
    requestRepo: RequestRepo,
    userRepo: UserRepo,
    cached: Cached,
    notifier: Notifier,
    timeline: lila.hub.actors.Timeline,
    indexer: lila.hub.actors.TeamSearch,
    modLog: ModlogApi,
    chatApi: lila.chat.ChatApi,
)(implicit ec: scala.concurrent.ExecutionContext) {

  import BSONHandlers._

  def team(id: Team.ID) = teamRepo.coll.byId[Team](id)

  def light(id: Team.ID) = teamRepo.coll.byId[LightTeam](id, $doc("name" -> true))

  def request(id: Team.ID) = requestRepo.coll.byId[Request](id)

  def create(setup: TeamSetup, me: User): Fu[Team] = {
    val s = setup.trim
    val team = Team.make(
      name = s.name,
      location = s.location,
      description = s.description,
      open = s.isOpen,
      createdBy = me,
    )
    teamRepo.coll.insert.one(team) >>
      memberRepo.add(team.id, me.id) >>- {
        cached invalidateTeamIds me.id
        indexer ! InsertTeam(team)
        timeline ! Propagate(
          TeamCreate(me.id, team.id),
        ).toFollowersOf(me.id)
        Bus.publish(CreateTeam(id = team.id, name = team.name, userId = me.id), "team")
      } inject team
  }

  def update(team: Team, edit: TeamEdit, me: User): Funit =
    edit.trim pipe { e =>
      teamRepo.update(team.id, e) >>
        lostChat(team, e.chat).map { kickFromChat(team.id, _) } >>
        // the old lines were only written for leaders
        (team.isChatFor(_.LEADERS) && e.chat != team.chat) ?? deleteChat(team.id) >>
        !team.leaders(me.id) ?? {
          modLog.teamEdit(me.id, team.createdBy, team.name)
        } >>
        // closed teams must stay out of search
        teamRepo.enabled(team.id).map {
          _ foreach { team => indexer ! InsertTeam(team) }
        }
    }

  private def lostChat(team: Team, chat: Team.ChatFor): Fu[Iterable[User.ID]] =
    if (chat == team.chat) fuccess(Nil)
    else if (chat == Team.ChatFor.NONE)
      memberRepo.userIdsByTeam(team.id).dmap(_.toSet ++ team.leaders)
    else if (chat == Team.ChatFor.LEADERS && team.isChatFor(_.MEMBERS))
      memberRepo.userIdsByTeam(team.id).dmap(_ filterNot team.leaders)
    else fuccess(Nil)

  // lila-ws only checks the chat access when the page connects
  private def kickFromChat(teamId: Team.ID, userIds: Iterable[User.ID]): Unit =
    if (userIds.nonEmpty) Bus.publish(ChatKick(teamId, userIds), "teamChatKick")

  private def deleteChat(teamId: Team.ID): Funit = {
    val chatId = lila.chat.Chat.Id(teamId)
    chatApi.deleteChat(chatId) >>- chatApi.cached.invalidate(chatId)
  }

  def kickFromChats(userId: User.ID): Funit =
    cached.teamIdsList(userId) map {
      _ foreach { kickFromChat(_, List(userId)) }
    }

  // closed teams included, they can be reopened with their chat
  def deleteChatLinesOf(user: User): Funit =
    memberRepo.teamIdsByUser(user.id) flatMap { teamIds =>
      chatApi.findAll(teamIds map lila.chat.Chat.Id.apply)
    } flatMap {
      _.filter(_ hasLinesOf user)
        .map(chatApi.deleteLinesAndNotify(_, user, _.Team))
        .sequenceFu
        .void
    }

  def mine(me: User): Fu[List[Team]] =
    cached teamIdsList me.id flatMap teamRepo.byIdsSortPopular

  def isSubscribed = memberRepo.isSubscribed _

  def subscribe = memberRepo.subscribe _

  def countTeamsOf(me: User) =
    cached teamIdsList me.id dmap (_.size)

  def hasTooManyTeams(user: User): Fu[Boolean] =
    countTeamsOf(user).dmap(_ >= Team.maxJoin)

  def hasTeams(me: User): Fu[Boolean] = cached.teamIds(me.id).map(_.value.nonEmpty)

  def countCreatedRecently(me: User): Fu[Int] =
    teamRepo.countCreatedSince(me.id, LilaTime.minusWeeks(nowInstant, 1))

  def requestsWithUsers(team: Team): Fu[List[RequestWithUser]] =
    requestRepo findByTeam team.id flatMap withVisibleUsers

  def requestsWithUsers(user: User): Fu[List[RequestWithUser]] =
    for {
      teamIds  <- teamRepo enabledTeamIdsByLeader user.id
      requests <- requestRepo findByTeams teamIds
      visible  <- withVisibleUsers(requests)
    } yield visible

  // leaders don't see the requests of shadowbanned users
  private def withVisibleUsers(requests: List[Request]): Fu[List[RequestWithUser]] =
    userRepo usersFromSecondary requests.map(_.user) map { users =>
      val visible = users.filterNot(_.marks.troll).map(u => u.id -> u).toMap
      requests.flatMap { request =>
        visible.get(request.user).map(RequestWithUser(request, _))
      }
    }

  private def invalidateNbRequests(teamId: Team.ID): Funit =
    teamRepo leadersOf teamId map {
      _ foreach cached.nbRequests.invalidate
    }

  def join(teamId: Team.ID, me: User, msg: Option[String]): Fu[Option[Requesting]] =
    teamRepo.enabled(teamId) flatMap {
      _ ?? { team =>
        if (team.open) doJoin(team, me) inject Joined(team).some
        else
          msg.fold(fuccess[Option[Requesting]](Motivate(team).some)) { txt =>
            createRequest(team, me, txt) inject Joined(team).some
          }
      }
    }

  def requestable(teamId: Team.ID, user: User): Fu[Option[Team]] =
    for {
      teamOption <- teamRepo enabled teamId
      able       <- teamOption.??(requestable(_, user))
    } yield teamOption filter (_ => able)

  def requestable(team: Team, user: User): Fu[Boolean] =
    for {
      belongs   <- belongsTo(team.id, user.id)
      requested <- requestRepo.exists(team.id, user.id)
    } yield !belongs && !requested

  def createRequest(team: Team, user: User, msg: String): Funit =
    requestable(team, user) flatMap {
      _ ?? {
        val request = Request.make(team = team.id, user = user.id, message = msg)
        requestRepo.coll.insert.one(request) >> invalidateNbRequests(team.id)
      }
    }

  def cancelRequest(teamId: Team.ID, user: User): Fu[Option[Team]] =
    teamRepo.coll.byId[Team](teamId) flatMap {
      _ ?? { team =>
        removeRequest(team.id, user) map (_ option team)
      }
    }

  private def removeRequest(teamId: Team.ID, user: User): Fu[Boolean] =
    requestRepo.cancel(teamId, user) flatMap { removed =>
      removed ?? invalidateNbRequests(teamId) inject removed
    }

  // false if the user can't be accepted because of the teams limit, the request then stays
  def processRequest(team: Team, request: Request, accept: Boolean): Fu[Boolean] =
    for {
      userOption <- accept ?? userRepo.byId(request.user)
      tooMany    <- userOption ?? hasTooManyTeams
      _ <- !tooMany ?? {
        requestRepo.coll.delete.one(request) >>
          invalidateNbRequests(team.id) >>
          userOption.??(user => doJoin(team, user) >> notifier.acceptRequest(team, request))
      }
    } yield !tooMany

  def deleteRequestsByUserId(userId: User.ID) =
    requestRepo.getByUserId(userId) flatMap {
      _.map { request =>
        requestRepo.remove(request.id) >> invalidateNbRequests(request.team)
      }.sequenceFu
    }

  private def doJoin(team: Team, user: User): Funit =
    !belongsTo(team.id, user.id) flatMap {
      _ ?? {
        memberRepo.add(team.id, user.id) >>
          teamRepo.incMembers(team.id, +1) >>- {
            cached invalidateTeamIds user.id
            timeline ! Propagate(TeamJoin(user.id, team.id)).toFollowersOf(user.id)
            Bus.publish(JoinTeam(id = team.id, userId = user.id), "team")
          }
      } recover lila.db.ignoreDuplicateKey
    } flatMap { _ => removeRequest(team.id, user).void }

  def quit(teamId: Team.ID, me: User): Fu[Option[Team]] =
    teamRepo.coll.byId[Team](teamId) flatMap {
      _ ?? { team =>
        doQuit(team, me.id) inject team.some
      }
    }

  def teamsOf(username: String) =
    cached.teamIdsList(User normalize username) flatMap {
      teamRepo.coll.byIds[Team](_, ReadPreference.secondaryPreferred)
    }

  // whether the user was a member
  private def doQuit(team: Team, userId: User.ID): Fu[Boolean] =
    memberRepo.remove(team.id, userId) flatMap { res =>
      if (res.n == 1) teamRepo.incMembers(team.id, -1)
      cached.invalidateTeamIds(userId)
      removeLeader(team.id, userId) >>-
        kickFromChat(team.id, List(userId)) inject (res.n == 1)
    }

  private def removeLeader(teamId: Team.ID, userId: User.ID): Funit =
    teamRepo.removeLeader(teamId, userId) >>- {
      cached.leaders invalidate teamId
      cached.nbRequests invalidate userId
    }

  def quitAll(userId: User.ID): Funit =
    cached.teamIdsList(userId) flatMap { teamIds =>
      memberRepo.removeByUser(userId) >>- cached.invalidateTeamIds(userId) >>
        deleteRequestsByUserId(userId) >>
        teamIds.map { teamRepo.incMembers(_, -1) }.sequenceFu.void >>
        teamRepo.teamIdsByLeader(userId).flatMap {
          _.map { removeLeader(_, userId) }.sequenceFu.void
        } >>-
        teamIds.foreach { kickFromChat(_, List(userId)) }
    }

  // only mods can kick the creator of the team
  def canKick(team: Team, username: String, me: User): Boolean = {
    val userId = User normalize username
    userId != team.createdBy || userId == me.id || Granter(_.ManageTeam)(me)
  }

  // whether a member was kicked
  def kick(team: Team, username: String, me: User): Fu[Boolean] = {
    val userId = User normalize username
    doQuit(team, userId) flatMap { wasMember =>
      wasMember ?? {
        (!team.leaders(me.id)).?? {
          modLog.teamKick(me.id, userId, team.name)
        } >>-
          Bus.publish(KickFromTeam(teamId = team.id, userId = userId), "teamKick")
      } inject wasMember
    }
  }

  private case class TagifyUser(value: String)
  implicit private val TagifyUserReads: Reads[TagifyUser] = Json.reads[TagifyUser]

  // none if refused, otherwise the given names that aren't members and were left out
  def setLeaders(
      team: Team,
      json: String,
      by: User,
      byMod: Boolean,
  ): Fu[Option[Set[String]]] = {
    val leaders: Set[User.ID] = Try {
      json.trim.nonEmpty ?? {
        Json.parse(json).validate[List[TagifyUser]] match {
          case JsSuccess(users, _) =>
            users
              .map(_.value.toLowerCase.trim)
              .filter(User.lishogiId !=)
              .toSet take 30
          case _ => Set.empty[User.ID]
        }
      }
    } getOrElse Set.empty
    memberRepo.filterUserIdsInTeam(team.id, leaders) flatMap { ids =>
      ids.nonEmpty ?? {
        if (
          ids(team.createdBy) || !team.leaders(team.createdBy) || by.id == team.createdBy || byMod
        ) {
          cached.leaders.put(team.id, fuccess(ids))
          logger.info(s"valid setLeaders ${team.id}: ${ids mkString ", "} by @${by.id}")
          teamRepo.setLeaders(team.id, ids) >>- {
            (team.leaders ++ ids).foreach(cached.nbRequests.invalidate)
            if (team.isChatFor(_.LEADERS)) kickFromChat(team.id, team.leaders diff ids)
          } inject
            (leaders diff ids).some
        } else {
          logger.info(s"invalid setLeaders ${team.id}: ${ids mkString ", "} by @${by.id}")
          fuccess(none)
        }
      }
    }
  }

  // same rules as teamView in lila-ws, which only checks when the page connects
  def canChat(teamId: Team.ID, userId: User.ID): Fu[Boolean] =
    team(teamId) flatMap {
      _.filterNot(_ isChatFor (_.NONE)) ?? { team =>
        val allowed =
          if (team.disabled) fuFalse
          else if (team isChatFor (_.LEADERS)) fuccess(team leaders userId)
          else memberRepo.exists(team.id, userId)
        allowed >>| userRepo.byId(userId).dmap(_ exists Granter(_.ChatTimeout))
      }
    }

  def isLeaderOf(leader: User.ID, member: User.ID) =
    cached.teamIdsList(member) flatMap { teamIds =>
      teamIds.nonEmpty ?? teamRepo.coll.exists($inIds(teamIds) ++ $doc("leaders" -> leader))
    }

  def enable(team: Team): Funit =
    teamRepo.enable(team).void >>
      // memberships of closed accounts are removed without updating closed teams
      recomputeNbMembers(team.id) >>
      memberRepo.userIdsByTeam(team.id).map {
        _ foreach cached.invalidateTeamIds
      } >>-
      (indexer ! InsertTeam(team))

  def disable(team: Team): Funit =
    teamRepo.disable(team).void >>
      memberRepo.userIdsByTeam(team.id).map { userIds =>
        userIds foreach cached.invalidateTeamIds
        kickFromChat(team.id, userIds.toSet ++ team.leaders)
      } >>
      requestRepo.removeByTeam(team.id) >>
      invalidateNbRequests(team.id) >>-
      (indexer ! RemoveTeam(team.id))

  // delete for ever, with members and requests but not forums
  def delete(team: Team): Funit =
    memberRepo.userIdsByTeam(team.id) flatMap { userIds =>
      teamRepo.coll.delete.one($id(team.id)) >>
        memberRepo.removeByteam(team.id) >>
        requestRepo.removeByTeam(team.id).void >>
        deleteChat(team.id) >>- {
          userIds foreach cached.invalidateTeamIds
          team.leaders foreach cached.nbRequests.invalidate
          indexer ! RemoveTeam(team.id)
        }
    }

  def syncBelongsTo(teamId: Team.ID, userId: User.ID): Boolean =
    cached.syncTeamIds(userId) contains teamId

  def belongsTo(teamId: Team.ID, userId: User.ID): Fu[Boolean] =
    cached.teamIds(userId) dmap (_ contains teamId)

  def leads(teamId: Team.ID, userId: User.ID): Fu[Boolean] =
    teamRepo.leads(teamId, userId)

  // existing teams, closed ones only if they are in `current`
  def filterExistingIds(ids: Set[Team.ID], current: Set[Team.ID]): Fu[Set[Team.ID]] =
    teamRepo.coll
      .distinctEasy[Team.ID, Set](
        "_id",
        $inIds(ids) ++ $or(teamRepo.enabledSelect, $inIds(current)),
        ReadPreference.secondaryPreferred,
      )

  def autocomplete(term: String, max: Int): Fu[List[Team]] =
    teamRepo.coll
      .find(
        $doc(
          "name".$startsWith(term, "i"),
          "enabled" -> true,
        ),
      )
      .sort($sort desc "nbMembers")
      .cursor[Team](ReadPreference.secondaryPreferred)
      .list(max)

  def nbRequests(teamId: Team.ID) = cached.nbRequests get teamId

  private[team] def recomputeNbMembers: Funit =
    teamRepo.coll
      .find($empty, $id(true).some)
      .cursor[Bdoc](ReadPreference.secondaryPreferred)
      .foldWhileM {} { (_, doc) =>
        (doc.string("_id") ?? recomputeNbMembers) inject Cursor.Cont {}
      }

  private[team] def recomputeNbMembers(teamId: Team.ID): Funit =
    memberRepo.countByTeam(teamId) flatMap { nb =>
      teamRepo.coll.updateField($id(teamId), "nbMembers", nb).void
    }
}
