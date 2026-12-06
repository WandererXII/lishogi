package controllers

import views._

import lila.api.Context
import lila.app._
import lila.common.HTTPRequest
import lila.game.NotationDump
import lila.game.Pov
import lila.round.JsonView.WithFlags
import lila.socket.Socket.SocketVersion

final class Analyse(
    env: Env,
    gameC: => Game,
    roundC: => Round,
) extends LilaController(env)
    with TheftPrevention {

  def requestAnalysis(id: String) =
    Auth { implicit ctx => me =>
      OptionFuResult(env.game.gameRepo game id) { game =>
        if (!game.analysable) fuccess(BadRequest)
        else
          env.shoginet.analyser(
            game,
            lila.shoginet.Work.Sender(
              userId = me.id.some,
              postGameStudy = none,
              ip = HTTPRequest.lastRemoteAddress(ctx.req).some,
              mod = isGranted(_.Hunter),
              system = false,
            ),
          ) flatMap {
            case true  => fuccess(NoContent)
            case false =>
              // already analysed meanwhile, or declined by the limiter
              env.analyse.analysisRepo.exists(game.id) map {
                case true => Conflict
                case false =>
                  TooManyRequests(
                    jsonError(
                      "Analysis request declined: daily limit reached or another analysis in progress",
                    ),
                  )
              }
          }
      }
    }

  def replay(pov: Pov, socketVersion: SocketVersion, userTv: Option[lila.user.User])(implicit
      ctx: Context,
  ) =
    if (HTTPRequest isCrawler ctx.req) replayBot(pov)
    else
      gameC.preloadUsers(pov.game) >> {
        (env.analyse.analyser get pov.game) zip
          (!pov.game.metadata.analysed ?? env.shoginet.api.userAnalysisExists(pov.gameId)) zip
          (pov.game.simulId ?? env.simul.repo.find) zip
          roundC.getGameChat(pov.game) zip
          env.bookmark.api.exists(pov.game, ctx.me) zip
          env.api.notationDump(
            pov.game,
            analysis = none,
            NotationDump.WithFlags(clocks = false),
          ) flatMap {
            case (
                  ((((analysis, analysisInProgress), simul), chat), bookmarked),
                  kif,
                ) =>
              env.api.roundApi.review(
                pov,
                tv = userTv.map { u =>
                  lila.round.OnUserTv(u.id)
                },
                analysis,
                withFlags = WithFlags(
                  movetimes = true,
                  clocks = true,
                ),
              ) map { data =>
                Ok(
                  html.analyse.replay(
                    pov,
                    data,
                    socketVersion,
                    kif.render,
                    analysis,
                    analysisInProgress,
                    simul,
                    userTv,
                    chat,
                    bookmarked = bookmarked,
                    myGameColor(pov.game).map(pov.game.player),
                  ),
                ).enableSharedArrayBuffer
              }
          }
      }

  def embed(gameId: String, color: String) =
    Action.async { implicit req =>
      env.game.gameRepo.game(gameId) flatMap {
        case Some(game) =>
          val pov = Pov(game, shogi.Color.fromSente(color == "sente"))
          env.api.roundApi.embed(
            pov,
            withFlags = WithFlags(),
          ) map { data =>
            Ok(html.analyse.embed(pov, data)).enableSharedArrayBuffer
          }
        case _ => fuccess(NotFound(html.analyse.embed.notFound))
      }
    }

  private def replayBot(pov: Pov)(implicit ctx: Context) =
    for {
      analysis <- env.analyse.analyser get pov.game
      simul    <- pov.game.simulId ?? env.simul.repo.find
      kif      <- env.api.notationDump(pov.game, analysis, NotationDump.WithFlags(clocks = false))
    } yield Ok(
      html.analyse.replayBot(
        pov,
        kif.render,
        simul,
      ),
    )
}
