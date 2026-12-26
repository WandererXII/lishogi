package controllers

import scala.concurrent.duration._
import scala.util.chaining._

import play.api.libs.json._
import play.api.mvc._

import akka.stream.scaladsl._

import lila.api.Context
import lila.api.GameApiV2
import lila.app._
import lila.common.HTTPRequest
import lila.common.IpAddress
import lila.common.config.MaxPerPage
import lila.common.config.MaxPerSecond
import lila.user.{ User => UserModel }

final class Api(
    env: Env,
    gameC: => Game,
) extends LilaController(env) {

  import Api._

  private val userApi = env.api.userApi
  private val gameApi = env.api.gameApi

  def index =
    Action {
      Ok(views.html.site.bits.api)
    }

  def user(name: String) =
    CookieBasedApiRequest { ctx =>
      env.user.repo named name flatMap {
        _ ?? { userJson(_, ctx.me, withCanChallenge = getBool("challenge")(ctx)) dmap some }
      } map toApiResult
    }

  private[controllers] def userJson(
      user: UserModel,
      as: Option[UserModel],
      withCanChallenge: Boolean,
  ): Fu[JsObject] =
    userApi.extended(user, as) zip
      (withCanChallenge && user.enabled).??(as.filter(user !=)).?? { me =>
        env.challenge.granter.canChallenge(me, user) dmap some
      } dmap { case (json, canChallenge) => json.add("canChallenge" -> canChallenge) }

  private[controllers] val UsersRateLimitPerIP = lila.memo.RateLimit.composite[IpAddress](
    key = "users.api.ip",
    enforce = env.net.rateLimit.value,
  )(
    ("fast", 1000, 10.minutes),
    ("slow", 30000, 1.day),
  )

  def usersByIds =
    Action.async(parse.tolerantText) { req =>
      val usernames = req.body.split(',').take(300).toList
      val ip        = HTTPRequest lastRemoteAddress req
      val cost      = (usernames.size / 4) max 1
      UsersRateLimitPerIP(ip, cost = cost) {
        lila.mon.api.users.increment(cost.toLong)
        env.user.repo nameds usernames map {
          _.map { env.user.jsonView(_, none) }
        } map toApiResult map toHttp
      }(rateLimitedFu)
    }

  def usersStatus =
    ApiRequest { req =>
      val ids = get("ids", req).??(_.split(',').take(50).toList map lila.user.User.normalize)
      env.user.lightUserApi asyncMany ids dmap (_.flatten) map { users =>
        toApiResult(users map statusJson)
      }
    }

  private[controllers] def statusJson(u: lila.common.LightUser): JsObject =
    lila.common.LightUser.lightUserWrites
      .writes(u)
      .add("online" -> env.socket.isOnline(u.id))
      .add("playing" -> env.round.playing(u.id))
      .add("streaming" -> env.streamer.liveStreamApi.userIds(u.id))

  private val UserGamesRateLimitPerIP = new lila.memo.RateLimit[IpAddress](
    credits = 10 * 1000,
    duration = 10.minutes,
    key = "user_games.api.ip",
  )

  private val UserGamesRateLimitPerUA = new lila.memo.RateLimit[String](
    credits = 10 * 1000,
    duration = 5.minutes,
    key = "user_games.api.ua",
  )

  private val UserGamesRateLimitGlobal = new lila.memo.RateLimit[String](
    credits = 20 * 1000,
    duration = 2.minute,
    key = "user_games.api.global",
  )

  private def UserGamesRateLimit(cost: Int, req: RequestHeader)(run: => Fu[ApiResult]) = {
    val ip = HTTPRequest lastRemoteAddress req
    UserGamesRateLimitPerIP(ip, cost = cost) {
      UserGamesRateLimitPerUA(~HTTPRequest.userAgent(req), cost = cost, msg = ip.value) {
        UserGamesRateLimitGlobal("-", cost = cost, msg = ip.value) {
          run
        }(fuccess(Limited))
      }(fuccess(Limited))
    }(fuccess(Limited))
  }

  private def gameFlagsFromRequest(req: RequestHeader) =
    lila.api.GameApi.WithFlags(
      analysis = getBool("with_analysis", req),
      moves = getBool("with_moves", req),
      sfens = getBool("with_sfens", req),
      moveTimes = getBool("with_movetimes", req),
      token = get("token", req),
      delayMoves = !get("key", req).exists(env.noDelaySecretSetting.get().value.contains),
    )

  // for mobile app
  def userGames(name: String) =
    ApiRequest { req =>
      val page = (getInt("page", req) | 1) atLeast 1 atMost 200
      val nb   = MaxPerPage((getInt("nb", req) | 10) atLeast 1 atMost 100)
      val cost = page * nb.value + 10
      UserGamesRateLimit(cost, req) {
        lila.mon.api.userGames.increment(cost.toLong)
        env.user.repo named name flatMap {
          _ ?? { user =>
            gameApi.byUser(
              user = user,
              rated = getBoolOpt("rated", req),
              playing = getBoolOpt("playing", req),
              analysed = getBoolOpt("analysed", req),
              withFlags = gameFlagsFromRequest(req),
              nb = nb,
              page = page,
            ) map some
          }
        } map toApiResult
      }
    }

  private val GameRateLimitPerIP = new lila.memo.RateLimit[IpAddress](
    credits = 100,
    duration = 1.minute,
    key = "game.api.one.ip",
  )

  def game(id: String) =
    ApiRequest { req =>
      GameRateLimitPerIP(HTTPRequest lastRemoteAddress req, cost = 1) {
        lila.mon.api.game.increment(1)
        gameApi.one(id take lila.game.Game.gameIdSize, gameFlagsFromRequest(req)) map toApiResult
      }(fuccess(Limited))
    }

  private val CrosstableRateLimitPerIP = new lila.memo.RateLimit[IpAddress](
    credits = 30,
    duration = 10.minutes,
    key = "crosstable.api.ip",
  )

  def crosstable(u1: String, u2: String) =
    ApiRequest { req =>
      CrosstableRateLimitPerIP(HTTPRequest lastRemoteAddress req, cost = 1) {
        env.game.crosstableApi.fetchOrEmpty(u1, u2) map { ct =>
          toApiResult {
            lila.game.JsonView.crosstableWrites.writes(ct).some
          }
        }
      }(fuccess(Limited))
    }

  def currentTournaments =
    ApiRequest { implicit req =>
      implicit val lang = reqLang
      env.tournament.pager.Featured.get flatMap
        env.tournament.apiJsonView.featured map Data.apply
    }

  def tournament(id: String) =
    ApiRequest { implicit req =>
      env.tournament.tournamentRepo byId id flatMap {
        _ ?? { tour =>
          val page = (getInt("page", req) | 1) atLeast 1 atMost 200
          env.tournament.jsonView(
            tour = tour,
            page = page.some,
            me = none,
            getUserTeamIds = _ => fuccess(Nil),
            getTeamName = env.team.getTeamName.apply _,
            playerInfoExt = none,
            socketVersion = none,
            partial = false,
          )(reqLang) map some
        }
      } map toApiResult
    }

  def tournamentGames(id: String) =
    Action.async { req =>
      env.tournament.tournamentRepo byId id flatMap {
        _ ?? { tour =>
          val config = GameApiV2.ByTournamentConfig(
            tournamentId = tour.id,
            format = GameApiV2.Format byRequest req,
            flags = gameC.requestNotationFlags(req, extended = false),
            perSecond = MaxPerSecond(20),
          )
          GlobalConcurrencyLimitPerIP(HTTPRequest lastRemoteAddress req)(
            env.api.gameApiV2.exportByTournament(config),
          ) { source =>
            val filename = env.api.gameApiV2.filename(tour, config)
            Ok.chunked(source)
              .withHeaders(
                noProxyBufferHeader,
                CONTENT_DISPOSITION -> s"attachment; filename=$filename",
              )
              .as(gameC gameContentType config)
          }.fuccess
        }
      }
    }

  def tournamentResults(id: String) =
    Action.async { implicit req =>
      env.tournament.tournamentRepo byId id flatMap {
        _ ?? { tour =>
          import lila.tournament.JsonView.playerResultWrites
          val nb = getInt("nb", req) | Int.MaxValue
          jsonStream {
            env.tournament.api
              .resultStream(tour, MaxPerSecond(40), nb)
              .map(playerResultWrites.writes)
          }.fuccess
        }
      }
    }

  def tournamentTeams(id: String) =
    Action.async {
      env.tournament.tournamentRepo byId id flatMap {
        _ ?? { tour =>
          env.tournament.jsonView.apiTeamStanding(tour) map { arr =>
            JsonOk(
              Json.obj(
                "id"    -> tour.id,
                "teams" -> arr,
              ),
            )
          }
        }
      }
    }

  def tournamentsByOwner(name: String) =
    Action.async { implicit req =>
      implicit val lang = reqLang
      (lila.user.User.normalize(name) != lila.user.User.lishogiId) ?? env.user.repo.named(
        name,
      ) flatMap {
        _ ?? { user =>
          val nb = getInt("nb", req) | Int.MaxValue
          jsonStream {
            env.tournament.api
              .byOwnerStream(user, MaxPerSecond(20), nb)
              .mapAsync(1)(env.tournament.apiJsonView.fullJson)
          }.fuccess
        }
      }
    }

  def gamesByUsersStream =
    AnonOrScopedBody(parse.tolerantText)()(
      anon = gamesByUsers(300),
      scoped = req => _ => gamesByUsers(500)(req),
    )

  def cloudEval =
    Action.async { req =>
      get("sfen", req).fold(notFoundJson("Missing SFEN")) { sfen =>
        JsonOptionOk(
          env.evalCache.api.getEvalJson(
            shogi.variant.Variant orDefault ~get("variant", req),
            shogi.format.forsyth.Sfen.clean(sfen),
            getInt("multiPv", req) | 1,
          ),
        )
      }
    }

  private def gamesByUsers(max: Int)(req: Request[String]) = {
    val userIds = req.body.split(',').view.take(max).map(lila.user.User.normalize).toSet
    jsonStreamWithKeepAlive(env.game.gamesByUsersStream(userIds))(req).fuccess
  }

  def eventStream =
    Scoped(_.Bot.Play, _.Board.Play, _.Challenge.Read) { _ => me =>
      env.round.proxyRepo.urgentGamesMax(me, lila.game.Game.maxPlaying) flatMap { povs =>
        env.challenge.api.createdByDestId(me.id) map { challenges =>
          sourceToNdJsonOption(env.api.eventStream(me, povs.map(_.game), challenges))
        }
      }
    }

  private[controllers] val UserActivityRateLimitPerIP = new lila.memo.RateLimit[IpAddress](
    credits = 15,
    duration = 2.minutes,
    key = "user_activity.api.ip",
  )

  def activity(name: String) =
    ApiRequest { implicit req =>
      implicit val lang = reqLang
      UserActivityRateLimitPerIP(HTTPRequest lastRemoteAddress req, cost = 1) {
        lila.mon.api.activity.increment(1)
        env.user.repo enabledNamed name flatMap {
          _ ?? { activityJson(_) dmap some }
        } map toApiResult
      }(fuccess(Limited))
    }

  private[controllers] def activityJson(user: UserModel)(implicit
      lang: play.api.i18n.Lang,
  ): Fu[JsArray] =
    env.activity.read.recent(user) flatMap {
      _.map { env.activity.jsonView(_, user) }.sequenceFu
    } dmap { JsArray(_) }

  def CookieBasedApiRequest(js: Context => Fu[ApiResult]) =
    Open { ctx =>
      js(ctx) map toHttp
    }
  def ApiRequest(js: RequestHeader => Fu[ApiResult]) =
    Action.async { req =>
      js(req) map toHttp
    }

  lazy val tooManyRequests =
    Results.TooManyRequests(jsonError("Error 429: Too many requests! Try again later."))
  def toApiResult(json: Option[JsValue]): ApiResult = json.fold[ApiResult](NoData)(Data.apply)
  def toApiResult(json: Seq[JsValue]): ApiResult    = Data(JsArray(json))

  def toHttp(result: ApiResult): Result =
    result match {
      case Limited    => tooManyRequests
      case NoData     => notFoundJsonSync()
      case Data(json) => Ok(json) as JSON
    }

  def jsonStream(makeSource: => Source[JsValue, _])(implicit req: RequestHeader): Result =
    GlobalConcurrencyLimitPerIP(HTTPRequest lastRemoteAddress req)(makeSource)(sourceToNdJson)

  def jsonStreamWithKeepAlive(
      makeSource: => Source[Option[JsValue], _],
  )(implicit req: RequestHeader): Result =
    GlobalConcurrencyLimitPerIP(HTTPRequest lastRemoteAddress req)(makeSource)(sourceToNdJsonOption)

  def sourceToNdJson(source: Source[JsValue, _]) =
    sourceToNdJsonString {
      source.map { o =>
        Json.stringify(o) + "\n"
      }
    }

  def sourceToNdJsonOption(source: Source[Option[JsValue], _]) =
    sourceToNdJsonString {
      source.map { _ ?? Json.stringify + "\n" }
    }

  private def sourceToNdJsonString(source: Source[String, _]) =
    Ok.chunked(source).as(ndJsonContentType) pipe noProxyBuffer

  private[controllers] val GlobalConcurrencyLimitPerIP = new lila.memo.ConcurrencyLimit[IpAddress](
    name = "API concurrency per IP",
    key = "api.ip",
    ttl = 1.hour,
    maxConcurrency = 2,
  )
  private[controllers] val GlobalConcurrencyLimitUser =
    new lila.memo.ConcurrencyLimit[lila.user.User.ID](
      name = "API concurrency per user",
      key = "api.user",
      ttl = 1.hour,
      maxConcurrency = 1,
    )
  private[controllers] def GlobalConcurrencyLimitPerIpAndUserOption[T](
      req: RequestHeader,
      me: Option[lila.user.User],
  )(makeSource: => Source[T, _])(makeResult: Source[T, _] => Result): Result =
    GlobalConcurrencyLimitPerIP
      .compose[T](HTTPRequest lastRemoteAddress req) {
        me.fold[Option[Source[T, _]]](some(makeSource)) { u =>
          GlobalConcurrencyLimitUser.compose[T](u.id)(some(makeSource))
        }
      }
      .fold(lila.memo.ConcurrencyLimit.limitedDefault(1))(makeResult)
}

private[controllers] object Api {

  sealed trait ApiResult
  case class Data(json: JsValue) extends ApiResult
  case object NoData             extends ApiResult
  case object Limited            extends ApiResult
}
