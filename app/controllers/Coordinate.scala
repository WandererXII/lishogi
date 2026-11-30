package controllers

import scala.concurrent.duration._

import lila.app._

final class Coordinate(env: Env) extends LilaController(env) {

  def home =
    Open { implicit ctx =>
      ctx.userId ?? { userId =>
        env.coordinate.api getScore userId map (_.some)
      } map { score =>
        views.html.coordinate.home(score)
      }
    }

  // normal play posts at most once per 30 seconds
  private val ScoreRateLimitPerUser = new lila.memo.RateLimit[lila.user.User.ID](
    credits = 100,
    duration = 10.minutes,
    key = "coordinate.score.user",
  )

  def score =
    AuthBody { implicit ctx => me =>
      implicit val body = ctx.body
      env.coordinate.forms.score
        .bindFromRequest()
        .fold(
          _ => fuccess(BadRequest),
          data =>
            ScoreRateLimitPerUser(me.id) {
              env.coordinate.api.addScore(me.id, data.isSente, data.score) >>
                env.coordinate.api.getScore(me.id).map { s =>
                  Ok(views.html.coordinate.scoreCharts(s))
                }
            }(rateLimitedFu),
        )
    }

}
