package controllers

import scala.concurrent.duration._

import play.api.libs.json.Json
import views._

import shogi.format.forsyth.Sfen
import shogi.format.usi.Usi
import shogi.variant.Standard
import shogi.variant.Variant

import lila.app._
import lila.common.HTTPRequest
import lila.common.IpAddress
import lila.game.Pov
import lila.study.JsonView.tagsWrites

final class UserAnalysis(
    env: Env,
) extends LilaController(env)
    with TheftPrevention {

  def index = load("", Standard)

  def parseArg(arg: String) =
    arg.split("/", 2) match {
      case Array(key) => load("", Variant orDefault key)
      case Array(key, sfen) =>
        Variant.byKey get key match {
          case Some(variant) => load(sfen, variant)
          case _             => load(arg, Standard)
        }
      case _ => load("", Standard)
    }

  def load(urlSfen: String, variant: Variant) =
    Open { implicit ctx =>
      val decodedSfen: Option[Sfen] = lila.common.String
        .decodeUriPath(urlSfen)
        .filter(_.trim.nonEmpty)
        .orElse(get("sfen")) map Sfen.clean
      val usis = get("moves").flatMap(ms => Usi.readList(ms.split('_').toList.take(300)))
      val pov  = usis.fold(makePov(decodedSfen, variant))(makePovWithUsis(decodedSfen, variant, _))
      val orientation = get("color").flatMap(shogi.Color.fromName) | pov.color
      val data = env.api.roundApi.userAnalysisJson(
        pov,
        ctx.pref,
        orientation,
        owner = false,
        me = ctx.me,
      )
      Ok(html.board.userAnalysis(data, pov)).enableSharedArrayBuffer.fuccess
    }

  private[controllers] def makePov(
      sfen: Option[Sfen],
      variant: Variant,
      imported: Boolean = false,
  ): Pov = {
    val position = shogi.Position(sfen, variant)
    makePovWithShogi(position, position.toSfen.some, imported)
  }

  private def makePovWithUsis(
      sfen: Option[Sfen],
      variant: Variant,
      usis: List[Usi],
      imported: Boolean = false,
  ): Pov = {
    val initialSfen = sfen.flatMap(_.toPosition(variant)).map(_.toSfen)
    val position = shogi.Replay.fromUsi(
      usis = usis,
      initialSfen = initialSfen,
      variant = variant,
    ) match {
      case shogi.Replay.Result.Complete(p)      => p
      case shogi.Replay.Result.Incomplete(p, _) => p
      case shogi.Replay.Result.InvalidSfen(_)   => shogi.Position(variant)
    }
    makePovWithShogi(position, initialSfen, imported)
  }

  private def makePovWithShogi(
      position: shogi.Position,
      initialSfen: Option[Sfen],
      imported: Boolean,
  ): Pov =
    Pov(
      lila.game.Game
        .make(
          position = position,
          initialSfen = initialSfen,
          sentePlayer = lila.game.Player.make(shogi.Sente),
          gotePlayer = lila.game.Player.make(shogi.Gote),
          mode = shogi.Mode.Casual,
          proMode = false,
          source = if (imported) lila.game.Source.Import else lila.game.Source.Api,
          notationImport = None,
        )
        .withId("synthetic"),
      initialSfen.flatMap(_.color) | shogi.Color.Sente,
    )

  private val NotationRateLimitPerIP = new lila.memo.RateLimit[IpAddress](
    credits = 15,
    duration = 1.minute,
    key = "analysis.notation.ip",
    enforce = env.net.rateLimit.value,
  )

  // XHR only
  def notation =
    OpenBody { implicit ctx =>
      implicit val req = ctx.body
      NotationRateLimitPerIP(HTTPRequest lastRemoteAddress ctx.req) {
        lila.study.StudyForm.importFree.form
          .bindFromRequest()
          .fold(
            jsonFormError,
            data =>
              lila.study.NotationImport
                .userAnalysis(data.notation)
                .fold(
                  err => BadRequest(err).fuccess,
                  { case (game, root, tags) =>
                    val pov = Pov(game, shogi.Sente)
                    val baseData = env.round.jsonView
                      .userAnalysisJson(
                        pov,
                        ctx.pref,
                        pov.color,
                        owner = false,
                        me = ctx.me,
                      )
                    Ok(
                      baseData ++ Json
                        .obj(
                          "treeParts" -> lila.study.JsonView.partitionTreeJsonWriter.writes(
                            root,
                          ),
                          "tags" -> tags,
                        )
                        .add("clock", game.clock.map(lila.game.JsonView.clockWriter.writes)),
                    ).fuccess
                  },
                ),
          )
      }(rateLimited(lila.i18n.I18nKeys.tooManyRequests.txt()).fuccess)
        .map(_ as JSON)
    }

  def help =
    Open { implicit ctx =>
      Ok(html.analyse.help(getBool("study"))).fuccess
    }
}
