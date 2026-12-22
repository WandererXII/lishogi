package controllers

import scala.concurrent.duration._

import play.api.libs.json.Json
import views._

import lila.app._
import lila.common.HTTPRequest
import lila.common.IpAddress

final class Importer(env: Env) extends LilaController(env) {

  private val ImportRateLimitPerIP = lila.memo.RateLimit.composite[IpAddress](
    key = "import.game.ip",
    enforce = env.net.rateLimit.value,
  )(
    ("fast", 5, 1.minute),
    ("slow", 30, 1.hour),
  )

  def importGame =
    OpenBody { implicit ctx =>
      fuccess {
        val notation = ctx.body.queryString.get("notation").flatMap(_.headOption).getOrElse("")
        val data     = lila.importer.ImportData(notation, None)
        Ok(html.game.importGame(env.importer.forms.importForm.fill(data)))
      }
    }

  def sendGame =
    OpenBody { implicit ctx =>
      implicit def req = ctx.body
      ImportRateLimitPerIP(HTTPRequest lastRemoteAddress ctx.req) {
        env.importer.forms.importForm
          .bindFromRequest()
          .fold(
            failure =>
              negotiate(
                html = Ok(html.game.importGame(failure)).fuccess,
                json = BadRequest(Json.obj("error" -> "Invalid notation")).fuccess,
              ),
            data =>
              env.importer.importer(data, ctx.userId) flatMap { game =>
                {
                  (ctx.userId ?? env.game.cached.clearNbImportedByCache) >>
                    (data.analyse.isDefined && ctx.isAuth && game.analysable) ?? {
                      env.shoginet
                        .analyser(
                          game,
                          lila.shoginet.Work.Sender(
                            userId = ctx.userId,
                            postGameStudy = none,
                            ip = HTTPRequest.lastRemoteAddress(ctx.req).some,
                            mod = isGranted(_.Hunter),
                            system = false,
                          ),
                        )
                        .void
                    }
                }.recover { case e =>
                  lila.log("importer").warn(s"Post-import step failed for game ${game.id}", e)
                } inject Redirect(routes.Round.gameOrChallengeDefault(game.id))
              } recoverWith { case e =>
                lila
                  .log("importer")
                  .warn(s"Import failed for a validated notation:\n${data.notation}", e)
                val message = "The game could not be imported, please try again later."
                negotiate(
                  html = Ok(
                    html.game.importGame(
                      env.importer.forms.importForm.fill(data).withError("notation", message),
                    ),
                  ).fuccess,
                  json = InternalServerError(jsonError(message)).fuccess,
                )
              },
          )
      } {
        negotiate(
          html = TooManyRequests("Too many games imported, please try again later.").fuccess,
          json =
            TooManyRequests(jsonError("Too many games imported, please try again later.")).fuccess,
        )
      }
    }
}
