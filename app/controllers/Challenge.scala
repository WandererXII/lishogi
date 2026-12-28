package controllers

import scala.annotation.nowarn
import scala.concurrent.duration._

import play.api.libs.json.JsObject
import play.api.libs.json.Json
import play.api.mvc.RequestHeader
import play.api.mvc.Result
import views.html

import lila.api.Context
import lila.app._
import lila.challenge.{ Challenge => ChallengeModel }
import lila.common.Bearer
import lila.common.HTTPRequest
import lila.common.IpAddress
import lila.game.AnonCookie
import lila.game.Pov
import lila.socket.Socket.SocketVersion
import lila.user.{ User => UserModel }

final class Challenge(
    env: Env,
) extends LilaController(env) {

  def api = env.challenge.api

  def all =
    Auth { implicit ctx => me =>
      if (HTTPRequest.acceptsJson(ctx.req)) allJson(me) map { JsonOk(_) }
      else XhrOrRedirectHome { allJson(me) map { JsonOk(_) } }
    }

  private[controllers] def allJson(me: UserModel): Fu[JsObject] =
    for {
      all <- api allFor me.id
      tourInfos = (all.in ::: all.out).flatMap(_.tourInfo).take(32)
      tourIds   = tourInfos.map(t => (t.tournamentId, lila.i18n.defaultLang))
      _ <- tourIds.nonEmpty ?? env.tournament.cached.nameCache.preloadMany(tourIds)
      arrIds = tourInfos.withFilter(t => t.withName).map(t => t.arrangementId)
      _ <- tourIds.nonEmpty ?? env.tournament.cached.arrangementNameCache.preloadMany(arrIds)
    } yield env.challenge.jsonView(all)

  def show(id: String, @nowarn("cat=unused") _color: Option[String]) =
    Open { implicit ctx =>
      showId(id)
    }

  protected[controllers] def showId(id: String)(implicit
      ctx: Context,
  ): Fu[Result] =
    OptionFuResult(api byId id)(showChallenge(_))

  protected[controllers] def showChallenge(
      c: ChallengeModel,
      error: Option[String] = None,
  )(implicit
      ctx: Context,
  ): Fu[Result] =
    env.challenge version c.id flatMap { version =>
      val mine = isMine(c)
      import lila.challenge.Direction
      val direction: Option[Direction] =
        if (mine) Direction.Out.some
        else if (isForMe(c)) Direction.In.some
        else none
      val json = env.challenge.jsonView.show(c, version, direction)
      c.tourInfo.filter(_.withName) ?? { ti =>
        env.tournament.cached.arrangementNameCache.preloadOne(ti.arrangementId)
      } >> negotiate(
        html =
          if (mine) fuccess {
            error match {
              case Some(e) => BadRequest(html.challenge.mine(c, json, e.some))
              case None    => Ok(html.challenge.mine(c, json, none))
            }
          }
          else
            for {
              user <- c.challengerUserId ?? env.user.repo.named
              busy <- ctx.me.ifTrue(c.active && c.destUserId.exists(ctx.userId.has)) ?? {
                api.tourBusyError(c, _)
              }
            } yield Ok(
              html.challenge
                .theirs(c, json, user, get("color") flatMap shogi.Color.fromName, busy),
            ),
        json = myFullId(c) map { fullId =>
          Ok(
            json ++ Json.obj("challenge" -> (json \ "challenge").as[JsObject].add("fullId", fullId)),
          ).noCache
        },
      ) flatMap withChallengeAnonCookie(mine && c.challengerIsAnon, c.id, c.finalColor)
    } dmap env.lilaCookie.ensure(ctx.req)

  // lets its owner play: only for the challenger
  private def myFullId(c: ChallengeModel)(implicit ctx: Context): Fu[Option[String]] =
    (c.accepted && isMine(c)) ?? env.game.gameRepo.game(c.id) dmap {
      _.map(Pov(_, c.finalColor)).filter(_.player.userId == c.challengerUserId).map(_.fullId)
    }

  private def isMine(challenge: ChallengeModel)(implicit ctx: Context) =
    challenge.isChallenger(ctx.me, HTTPRequest anonSecret ctx.req)

  private def isForMe(challenge: ChallengeModel)(implicit ctx: Context) =
    challenge.destUserId.fold(true)(ctx.userId.contains)

  def accept(id: String, color: Option[String]) =
    Open { implicit ctx =>
      OptionFuResult(api byId id) { c =>
        val cc = color flatMap shogi.Color.fromName
        isForMe(c) ?? api
          .accept(c, ctx.me, HTTPRequest anonSecret ctx.req, cc)
          .flatMap {
            case Some(pov) =>
              negotiate(
                html = Redirect(routes.Round.gameOrChallengeDefault(pov.gameId)).fuccess,
                json = env.api.roundApi.player(pov, none) map { Ok(_) },
              ) flatMap withChallengeAnonCookie(ctx.isAnon, pov.gameId, pov.color)
            case None =>
              negotiate(
                html = Redirect(
                  // the game of an open challenge may have just started,
                  // the challenge page gives an anonymous first joiner their player cookie
                  if (c.isOpen) routes.Challenge.show(c.id)
                  else routes.Round.gameOrChallengeDefault(c.id),
                ).fuccess,
                json = isWaiting(id) flatMap {
                  case true => jsonOkResult.fuccess
                  case false =>
                    ctx.me.ifTrue(c.active) ?? { api.tourBusyError(c, _) } map {
                      _.fold(notFoundJsonSync("The challenge is no longer available")) { err =>
                        BadRequest(jsonError(err))
                      }
                    }
                },
              )
          }
      }
    }

  // the first to join an open challenge has no game yet
  private def isWaiting(id: String)(implicit ctx: Context): Fu[Boolean] =
    api byId id dmap { _.exists(c => c.isOpen && c.active && isMine(c)) }

  def apiAccept(id: String) =
    Scoped(_.Challenge.Write, _.Bot.Play, _.Board.Play) { implicit req => me =>
      implicit val lang = reqLang
      api.onlineByIdFor(id, me) flatMap {
        _ ?? { api.accept(_, me.some, none) }
      } flatMap { res =>
        if (res.isDefined) jsonOkResult.fuccess
        else
          env.bot.player.rematchAccept(id, me) flatMap {
            case true => jsonOkResult.fuccess
            case _ =>
              api.onlineByIdFor(id, me) flatMap {
                _ ?? { api.tourBusyError(_, me) }
              } flatMap {
                _.fold(notFoundJson()) { err => BadRequest(jsonError(err)).fuccess }
              }
          }
      }
    }

  private def withChallengeAnonCookie(cond: Boolean, gameId: String, color: shogi.Color)(
      res: Result,
  )(implicit ctx: Context): Fu[Result] =
    cond ?? {
      env.game.gameRepo.game(gameId).map {
        _ map { game =>
          env.lilaCookie.cookie(
            AnonCookie.name,
            game.player(color).id,
            maxAge = AnonCookie.maxAge.some,
            httpOnly = false.some,
          )
        }
      }
    } map { cookieOption =>
      cookieOption.fold(res) { res.withCookies(_) }
    }

  def decline(id: String) =
    AuthBody { implicit ctx => me =>
      implicit val req = ctx.body
      OptionFuResult(api byId id) { c =>
        if (c.destUserId has me.id) okWhenDone {
          import play.api.data._
          val reason = Form(Forms.single("reason" -> Forms.text)).bindFromRequest().value
          api.decline(c, reason map ChallengeModel.DeclineReason.apply)
        }
        else notFound
      }
    }
  def apiDecline(id: String) =
    Scoped(_.Challenge.Write, _.Bot.Play, _.Board.Play) { _ => me =>
      api.activeByIdFor(id, me) flatMap {
        case None =>
          env.bot.player.rematchDecline(id, me) flatMap {
            case true => jsonOkResult.fuccess
            case _    => notFoundJson()
          }
        case Some(c) => api.decline(c) inject jsonOkResult
      }
    }

  def cancel(id: String) =
    Open { implicit ctx =>
      OptionFuResult(api byId id) { c =>
        if (isMine(c)) okWhenDone(api cancel c)
        else notFound
      }
    }

  private def okWhenDone(fu: Funit)(implicit ctx: Context): Fu[Result] =
    fu >> negotiate(html = fuccess(Ok("ok")), json = fuccess(jsonOkResult))

  private val ChallengeIpRateLimit = new lila.memo.RateLimit[IpAddress](
    100,
    10.minute,
    key = "challenge.create.ip",
    enforce = env.net.rateLimit.value,
  )

  private val ChallengeUserRateLimit = lila.memo.RateLimit.composite[lila.user.User.ID](
    key = "challenge.create.user",
    enforce = env.net.rateLimit.value,
  )(
    ("fast", 5, 1.minute),
    ("slow", 30, 1.day),
  )

  def toFriend(id: String) =
    AuthBody { implicit ctx => _ =>
      import play.api.data._
      import play.api.data.Forms._
      implicit def req = ctx.body
      OptionFuResult(api byId id) { c =>
        // tournament challenges are only for the players of the arrangement
        if (!isMine(c) || c.tourInfo.isDefined) notFound
        else if (!c.active || c.destUser.isDefined || c.isOpen)
          Redirect(routes.Challenge.show(c.id)).fuccess
        else
          Form(
            single(
              "username" -> lila.user.UserForm.usernameField,
            ),
          ).bindFromRequest()
            .fold(
              err =>
                err("username").value
                  .filter(_.trim.nonEmpty)
                  .fold(
                    Redirect(routes.Challenge.show(c.id)).fuccess,
                  )(cannotInvite(c, _)),
              username =>
                ChallengeIpRateLimit(HTTPRequest lastRemoteAddress req) {
                  env.user.repo enabledNamed username flatMap {
                    case None                       => cannotInvite(c, username)
                    case Some(dest) if ctx.is(dest) => Redirect(routes.Challenge.show(c.id)).fuccess
                    case Some(dest) =>
                      env.challenge.granter(ctx.me, dest, c.perfType) flatMap {
                        case Some(denied) =>
                          showChallenge(c, lila.challenge.ChallengeDenied.translated(denied).some)
                        case None =>
                          api.setDestUser(c, dest) flatMap {
                            case true => Redirect(routes.Challenge.show(c.id)).fuccess
                            case false =>
                              api byId c.id flatMap {
                                // nothing changed meanwhile, so it's the limit of ongoing games
                                case Some(c) if c.active && c.destUser.isEmpty =>
                                  showChallenge(
                                    c,
                                    lila.i18n.I18nKeys.youOrXTooManyGames.txt(dest.username).some,
                                  )
                                case _ => Redirect(routes.Challenge.show(c.id)).fuccess
                              }
                          }
                      }
                  }
                }(rateLimitedFu),
            )
      }
    }

  private def cannotInvite(c: ChallengeModel, username: String)(implicit ctx: Context) =
    showChallenge(c, lila.i18n.I18nKeys.youCannotChallengeX.txt(username).some)

  def tournament(tourId: lila.tournament.Tournament.ID, arrId: lila.tournament.Arrangement.ID) =
    AuthBody { implicit ctx => me =>
      OptionFuResult(
        for {
          tour <- env.tournament.api.get(tourId).dmap(_.filter(_.hasArrangements))
          arr <- tour ?? { t =>
            {
              val fullArrId = if (t.isRobin) s"${t.id}/$arrId" else arrId
              env.tournament.api.getArrangementById(t, fullArrId)
            }
          }
          tourArr = tour zip arr
        } yield tourArr,
      ) { case (tour, arr) =>
        ChallengeIpRateLimit(HTTPRequest lastRemoteAddress ctx.req) {
          for {
            _ <- env.tournament.cached.nameCache.preloadOne((tour.id, lila.i18n.defaultLang))
            _ <- tour.isOrganized ?? env.tournament.cached.arrangementNameCache.preloadOne(arr.id)
            playersActive <- env.tournament.api.arrangementPlayersActive(tour, arr)
            res <- api
              .makeTourChallenge(tour, arr, me, playersActive)
              .fold(
                err => BadRequest(jsonError(err.getMessage)),
                challenge =>
                  Ok(
                    Json.obj(
                      "redirect" -> routes.Challenge.show(challenge.id).url,
                    ),
                  ),
              )
          } yield (res)
        }(rateLimitedFu)
      }
    }

  def apiCreate(userId: String) =
    ScopedBody(_.Challenge.Write, _.Bot.Play, _.Board.Play) { implicit req => me =>
      implicit val lang = reqLang
      env.setup.forms.api
        .user(me)
        .bindFromRequest()
        .fold(
          err => jsonFormError(err),
          config => {
            val cost = if (me.isApiHog) 0 else 1
            ChallengeIpRateLimit(HTTPRequest lastRemoteAddress req, cost = cost) {
              ChallengeUserRateLimit(me.id, cost = cost) {
                env.user.repo enabledById userId.toLowerCase flatMap {
                  case None => BadRequest(jsonError("No such user")).fuccess
                  case destUser =>
                    import lila.challenge.Challenge._
                    val timeControl = config.clock map {
                      TimeControl.Clock.apply
                    } orElse config.days.map {
                      TimeControl.Correspondence.apply
                    } getOrElse TimeControl.Unlimited
                    env.game.idGenerator.game flatMap { id =>
                      val challenge = lila.challenge.Challenge.make(
                        id = id,
                        variant = config.variant,
                        initialSfen = config.sfen,
                        timeControl = timeControl,
                        mode = config.mode,
                        proMode = config.proMode,
                        color = config.color.name,
                        challenger = ChallengeModel.toRegistered(config.variant, timeControl)(me),
                        destUser = destUser,
                        rematchOf = none,
                      )
                      (destUser, config.acceptByToken) match {
                        case (Some(dest), Some(strToken)) =>
                          apiChallengeAccept(dest, challenge, strToken)
                        case _ =>
                          destUser ?? {
                            env.challenge.granter(me.some, _, config.perfType)
                          } flatMap {
                            case Some(denied) =>
                              BadRequest(
                                jsonError(lila.challenge.ChallengeDenied.translated(denied)),
                              ).fuccess
                            case _ =>
                              (env.challenge.api create challenge) map {
                                case true =>
                                  JsonOk(
                                    env.challenge.jsonView
                                      .api(
                                        challenge,
                                        SocketVersion(0),
                                        lila.challenge.Direction.Out.some,
                                      ),
                                  )
                                case false =>
                                  BadRequest(jsonError("Challenge not created"))
                              }
                          } map (_ as JSON)
                      }
                    }
                }
              }(rateLimitedFu)
            }(rateLimitedFu)
          },
        )
    }

  private def apiChallengeAccept(
      dest: UserModel,
      challenge: lila.challenge.Challenge,
      strToken: String,
  )(implicit req: RequestHeader) =
    env.oAuth.server.auth(
      Bearer(strToken),
      List(lila.oauth.OAuthScope.Challenge.Write),
      req.some,
    ) flatMap {
      _.fold(
        err => BadRequest(jsonError(err.message)).fuccess,
        scoped =>
          if (scoped.user is dest)
            env.challenge.api.oauthAccept(dest, challenge) map {
              case None => BadRequest(jsonError("Couldn't create game"))
              case Some(g) =>
                Ok(
                  Json.obj(
                    "game" -> env.game.jsonView(g),
                  ),
                )
            }
          else BadRequest(jsonError("dest and accept user don't match")).fuccess,
      )
    }

  def openCreate =
    OpenBody { implicit ctx =>
      implicit val req = ctx.body
      env.setup.forms.api.open
        .bindFromRequest()
        .fold(
          err => jsonFormError(err),
          config =>
            ChallengeIpRateLimit(HTTPRequest lastRemoteAddress req) {
              import lila.challenge.Challenge._
              val timeControl = TimeControl.make(config.clock, config.days)
              env.game.idGenerator.game flatMap { id =>
                val challenge = lila.challenge.Challenge
                  .make(
                    id = id,
                    variant = config.variant,
                    initialSfen = config.sfen,
                    timeControl = timeControl,
                    mode = shogi.Mode(config.rated),
                    proMode = config.proMode,
                    color = "random",
                    challenger = Challenger.Open,
                    destUser = none,
                    rematchOf = none,
                    isOpen = true,
                  )
                (env.challenge.api create challenge) map {
                  case true =>
                    JsonOk(
                      env.challenge.jsonView.api(challenge, SocketVersion(0), none) ++ Json.obj(
                        "urlSente" -> s"${env.net.baseUrl}/${challenge.id}?color=sente",
                        "urlGote"  -> s"${env.net.baseUrl}/${challenge.id}?color=gote",
                      ),
                    )
                  case false =>
                    BadRequest(jsonError("Challenge not created"))
                }
              }
            }(rateLimitedFu) dmap (_ as JSON),
        )
    }

  def rematchOf(gameId: String) =
    Auth { implicit ctx => me =>
      OptionFuResult(env.game.gameRepo game gameId) { g =>
        Pov.opponentOfUserId(g, me.id).flatMap(_.userId) ?? env.user.repo.byId flatMap {
          _ ?? { opponent =>
            ChallengeIpRateLimit(HTTPRequest lastRemoteAddress ctx.req) {
              env.challenge.granter(me.some, opponent, g.perfType) flatMap {
                case Some(d) =>
                  BadRequest(jsonError {
                    lila.challenge.ChallengeDenied translated d
                  }).fuccess
                case _ =>
                  api.sendRematchOf(g, me) map {
                    case true => jsonOkResult
                    case _ => BadRequest(jsonError(lila.i18n.I18nKeys.failedToCreateRematch.txt()))
                  }
              }
            }(rateLimitedFu)
          }
        }
      }
    }
}
