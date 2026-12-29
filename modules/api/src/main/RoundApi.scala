package lila.api

import play.api.libs.json._

import lila.analyse.Analysis
import lila.analyse.{ JsonView => analysisJson }
import lila.common.HTTPRequest
import lila.game.Game
import lila.game.Pov
import lila.pref.Pref
import lila.round.Forecast
import lila.round.JsonView
import lila.round.JsonView.WithFlags
import lila.security.Granter
import lila.simul.Simul
import lila.tournament.{ GameView => TourView }
import lila.tree.Node.partitionTreeJsonWriter
import lila.user.User

final private[api] class RoundApi(
    jsonView: JsonView,
    forecastApi: lila.round.ForecastApi,
    bookmarkApi: lila.bookmark.BookmarkApi,
    tourApi: lila.tournament.TournamentApi,
    simulApi: lila.simul.SimulApi,
    userRepo: lila.user.UserRepo,
    getTeamName: lila.team.GetTeamName,
    getLightUser: lila.common.LightUser.GetterSync,
)(implicit ec: scala.concurrent.ExecutionContext) {

  def player(pov: Pov, tour: Option[TourView])(implicit
      ctx: Context,
  ): Fu[JsObject] = {
    jsonView.playerJson(
      pov,
      ctx.pref,
      ctx.me filter pov.player.isUser,
      withFlags = roundFlags,
      nvui = ctx.blind,
    ) zip
      (pov.game.simulId ?? simulApi.find) zip
      forecastApi.loadForDisplay(pov) zip
      bookmarkApi.exists(pov.game, ctx.me) map { case (((json, simul), forecast), bookmarked) =>
        (
          withTournament(pov, tour) _ compose
            withSimul(simul) compose
            withMoves(pov) compose
            withBookmark(bookmarked) compose
            withForecast(pov, forecast)
        )(json)
      }
  }
    .mon(_.round.api.player)

  // the player's json, reduced to what the app stores of a correspondence game
  def push(pov: Pov): Fu[JsObject] =
    pov.player.userId.??(userRepo.byId) flatMap { user =>
      jsonView.playerJson(pov, Pref.default, user, WithFlags(), nvui = false) zip
        tourApi.gameView.mobile(pov.game) map { case (json, tour) =>
          withTournament(pov, tour)(RoundApi.withoutPerfs(json) - "pref") +
            ("steps" -> RoundApi.shortSteps(pov.game))
        }
    }

  def watcher(
      pov: Pov,
      tour: Option[TourView],
      tv: Option[lila.round.OnTv],
  )(implicit ctx: Context): Fu[JsObject] = {
    jsonView.watcherJson(
      pov,
      ctx.pref,
      ctx.me,
      tv,
      withFlags = roundFlags,
    ) zip
      (pov.game.simulId ?? simulApi.find) zip
      bookmarkApi.exists(pov.game, ctx.me) map { case ((json, simul), bookmarked) =>
        (
          withTournament(pov, tour) _ compose
            withSimul(simul) compose
            withBookmark(bookmarked) compose
            withMoves(pov)
        )(json)
      }
  }
    .mon(_.round.api.watcher)

  def review(
      pov: Pov,
      tv: Option[lila.round.OnTv] = None,
      analysis: Option[Analysis] = None,
      withFlags: WithFlags,
  )(implicit ctx: Context): Fu[JsObject] = {
    jsonView.watcherJson(
      pov,
      ctx.pref,
      ctx.me,
      tv,
      withFlags = withFlags.copy(blurs = ctx.me ?? Granter(_.ViewBlurs)),
    ) zip
      tourApi.gameView.analysis(pov.game) zip
      (pov.game.simulId ?? simulApi.find) zip
      bookmarkApi.exists(pov.game, ctx.me) map { case (((json, tour), simul), bookmarked) =>
        (
          withTournament(pov, tour) _ compose
            withSimul(simul) compose
            withBookmark(bookmarked) compose
            withTree(pov, analysis, withFlags) compose
            withAnalysis(pov.game, analysis)
        )(json)
      }
  }
    .mon(_.round.api.watcher)

  def embed(
      pov: Pov,
      analysis: Option[Analysis] = None,
      withFlags: WithFlags,
  ): Fu[JsObject] =
    fuccess {
      (
        withTree(pov, analysis, withFlags) _ compose
          withAnalysis(pov.game, analysis) _
      )(jsonView.embedJson(pov))
    }
      .mon(_.round.api.embed)

  def userAnalysisJson(
      pov: Pov,
      pref: Pref,
      orientation: shogi.Color,
      owner: Boolean,
      me: Option[User],
  ): JsObject =
    withTree(pov, analysis = none, WithFlags()) {
      jsonView.userAnalysisJson(pov, pref, orientation, owner = owner, me = me)
    }

  private def roundFlags(implicit ctx: Context) =
    WithFlags(
      movetimes = !HTTPRequest.acceptsApiJson(ctx.req),
      blurs = ctx.me ?? Granter(_.ViewBlurs),
    )

  private def withTree(pov: Pov, analysis: Option[Analysis], withFlags: WithFlags)(
      obj: JsObject,
  ) =
    obj + ("treeParts" -> partitionTreeJsonWriter.writes(
      lila.round.TreeBuilder(pov.game, analysis, withFlags),
    ))

  private def withMoves(pov: Pov)(json: JsObject)(implicit ctx: Context) =
    (json + ("usis" -> Json.toJson(pov.game.usis.map(_.usi))))
      .add("moveClocks" -> pov.game.moveClocks.ifFalse(HTTPRequest.acceptsApiJson(ctx.req)).map {
        _.map(c => Json.arr(c.time.centis, c.periods))
      })
      .add("steps" -> HTTPRequest.acceptsApiJson(ctx.req).option(RoundApi.steps(pov.game)))

  private def withBookmark(v: Boolean)(json: JsObject) =
    json.add("bookmarked" -> v)

  private def withForecast(pov: Pov, forecast: Option[Forecast])(json: JsObject)(implicit
      ctx: Context,
  ) =
    if (HTTPRequest acceptsApiJson ctx.req)
      json.add("forecast"    -> pov.game.forecastable.option(RoundApi.forecast(pov, forecast)))
    else json.add("forecast" -> forecast.map(_.steps))

  private def withAnalysis(g: Game, o: Option[Analysis])(json: JsObject) =
    json.add(
      "analysis",
      o.map { a =>
        analysisJson.bothPlayers(g, a)
      },
    )

  def withTournament(pov: Pov, viewO: Option[TourView])(json: JsObject) =
    json.add("tournament" -> viewO.map { v =>
      Json
        .obj(
          "id"      -> v.tour.id,
          "name"    -> v.tour.name,
          "format"  -> v.tour.format.key,
          "running" -> v.tour.isStarted,
        )
        .add("secondsToFinish" -> v.tour.isStarted.option(v.tour.secondsToFinish))
        .add("berserkable" -> v.tour.isStarted.option(v.tour.berserkable))
        // mobile app API BC / should use game.expiration instead
        .add("nbSecondsForFirstMove" -> v.tour.isStarted.option {
          pov.game.timeForFirstMove.toSeconds
        })
        .add("ranks" -> v.ranks.map { r =>
          Json.obj(
            "sente" -> r.senteRank,
            "gote"  -> r.goteRank,
          )
        })
        .add(
          "top",
          v.top.map {
            lila.tournament.JsonView.top(_, getLightUser)
          },
        )
        .add(
          "team",
          v.teamVs.map(_.teams(pov.color)) map { id =>
            Json.obj("name" -> getTeamName(id))
          },
        )
    })

  private def withSimul(simulOption: Option[Simul])(json: JsObject) =
    json.add(
      "simul",
      simulOption.map { simul =>
        Json.obj(
          "id"        -> simul.id,
          "hostId"    -> simul.hostId,
          "name"      -> simul.name,
          "nbPlaying" -> simul.playingPairings.size,
        )
      },
    )
}

private object RoundApi {

  // starts with the initial position, which has no usi
  def steps(game: Game): JsArray = {
    val ply = game.position.startedAtPly
    JsArray(
      Json.obj("ply" -> ply) +: game.usis.zipWithIndex.map { case (usi, i) =>
        Json.obj("ply" -> (ply + i + 1), "usi" -> usi.usi)
      },
    )
  }

  def withoutPerfs(json: JsObject): JsObject =
    List("player", "opponent").foldLeft(json) { (js, side) =>
      js.transform((__ \ side \ "user" \ "perfs").json.prune) getOrElse js
    }

  def shortSteps(game: Game): JsArray =
    JsArray(JsObject.empty +: game.usis.map(usi => Json.obj("usi" -> usi.usi)))

  def forecast(pov: Pov, forecast: Option[Forecast]): JsObject =
    if (pov.forecastable)
      forecast.fold(Json.obj("none" -> true))(fc => Json.obj("steps" -> fc.steps))
    else Json.obj("onMyTurn" -> true)
}
