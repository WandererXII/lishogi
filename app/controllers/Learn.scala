package controllers

import play.api.libs.json._
import views.html

import lila.app._

final class Learn(env: Env) extends LilaController(env) {

  import lila.learn.JSONHandlers._
  import lila.learn.LearnForm._

  def index =
    Open { implicit ctx =>
      pageHit
      negotiate(
        html = ctx.me
          .?? { me =>
            env.learn.api.get(me) map { Json.toJson(_) } map some
          }
          .map { progress =>
            Ok(html.learn.index(progress, ctx.pref))
          },
        json = ctx.me.fold(BadRequest("Not logged in").fuccess) { me =>
          env.learn.api.get(me) map { Json.toJson(_) } dmap { JsonOk(_) }
        },
      )
    }

  def score =
    AuthBody { implicit ctx => me =>
      implicit val body = ctx.body
      scoreForm
        .bindFromRequest()
        .fold(
          jsonFormError,
          entry =>
            env.learn.api.setScore(me, entry) map {
              case Some(progress) =>
                Ok(Json.obj("ok" -> true, "stage" -> progress.stages.get(entry.stage)))
              case None => BadRequest(jsonError(tooManyStages))
            },
        )
    }

  def scores =
    AuthBody { implicit ctx => me =>
      implicit val body = ctx.body
      scoresForm
        .bindFromRequest()
        .fold(
          jsonFormError,
          scores =>
            env.learn.api.setScores(me, scores) map {
              case Some(_) => Ok(Json.obj("ok" -> true))
              case None    => BadRequest(jsonError(tooManyStages))
            },
        )
    }

  private val tooManyStages = s"Too many stages, the limit is ${lila.learn.LearnProgress.maxStages}"

  def reset =
    AuthBody { _ => me =>
      env.learn.api.reset(me) inject Ok(Json.obj("ok" -> true))
    }
}
