package controllers

import scala.concurrent.duration._

import play.api.libs.json._
import play.api.mvc._
import views._

import lila.api.Context
import lila.app._
import lila.chat.Chat
import lila.common.HTTPRequest
import lila.simul.{ Simul => Sim }

final class Simul(
    env: Env,
    apiC: => Team,
) extends LilaController(env) {

  private def forms = lila.simul.SimulForm

  private def simulNotFound(implicit ctx: Context) = NotFound(html.simul.bits.notFound())

  val home = Open { implicit ctx =>
    pageHit
    fetchHome map { case (((pending, created), started), finished) =>
      Ok(html.simul.home(pending, created, started, finished))
    }
  }

  val apiList = Action.async {
    fetchCurrent(none) zip env.simul.repo.allFinishedFeaturable(20) flatMap {
      case (((pending, created), started), finished) =>
        env.simul.jsonView.apiAll(pending, created, started, finished) map { json =>
          Ok(json) as JSON
        }
    }
  }

  val homeReload = Open { implicit ctx =>
    fetchHome map { case (((pending, created), started), finished) =>
      Ok(html.simul.homeInner(pending, created, started, finished))
    }
  }

  def finished(page: Int) =
    Open { implicit ctx =>
      Reasonable(page) {
        env.simul.repo.finishedFeaturablePager(page) map { pag =>
          Ok(html.simul.home.finished(pag))
        }
      }
    }

  private def fetchHome(implicit ctx: Context) =
    fetchCurrent(ctx.me) zip env.simul.repo.finishedFeaturablePager(1)

  private def fetchCurrent(me: Option[lila.user.User]) =
    me.?? { u =>
      env.simul.repo.findPending(u.id)
    } zip
      env.simul.allCreatedFeaturable.get {} zip
      env.simul.repo.allStarted

  def show(id: String) =
    Open { implicit ctx =>
      // get the version before reading the simul, so the page replays room events after the read
      env.simul.repo.hostId(id) flatMap {
        _ ?? { _ =>
          env.simul.version(id) flatMap { v => env.simul.repo find id dmap2 { v -> _ } }
        }
      } flatMap [Result] {
        case None => simulNotFound.fuccess
        case Some((version, sim)) =>
          for {
            team <- sim.team ?? env.team.api.team
            isIn <- team ?? { t => ctx.userId ?? { env.team.api.belongsTo(t.id, _) } }
            json <- env.simul.jsonView(
              sim,
              team.map { t => lila.simul.SimulTeam(t.name, isIn) },
            )
            chat <- canHaveChat ?? env.chat.api.cached
              .findMine(Chat.Id(sim.id), ctx.me)
              .map(some)
            _ <- chat ?? { c =>
              env.user.lightUserApi.preloadMany(c.chat.userIds)
            }
            stream <- env.streamer.liveStreamApi one sim.hostId
          } yield html.simul.show(sim, version, json, chat, stream, team)
      } dmap (_.noCache)
    }

  private[controllers] def canHaveChat(implicit ctx: Context): Boolean =
    !ctx.kid &&                                    // no public chats for kids
      (ctx.isAuth || HTTPRequest.isHuman(ctx.req)) // anon can see public chats

  def hostPing(simulId: String) =
    Open { implicit ctx =>
      AsHost(simulId) { simul =>
        env.simul.api hostPing simul inject jsonOkResult
      }
    }

  def start(simulId: String) =
    Open { implicit ctx =>
      AsHost(simulId) { simul =>
        env.simul.api start simul.id inject jsonOkResult
      }
    }

  def abort(simulId: String) =
    Open { implicit ctx =>
      AsHost(simulId) { simul =>
        env.simul.api abort simul.id inject jsonOkResult
      }
    }

  def accept(simulId: String, userId: String) =
    Open { implicit ctx =>
      AsHost(simulId) { simul =>
        env.simul.api.accept(simul.id, userId, accepted = true) inject jsonOkResult
      }
    }

  def reject(simulId: String, userId: String) =
    Open { implicit ctx =>
      AsHost(simulId) { simul =>
        env.simul.api.accept(simul.id, userId, accepted = false) inject jsonOkResult
      }
    }

  def form =
    Auth { implicit ctx => me =>
      NoLameOrBot {
        apiC.teamsIBelongTo(me) map { teams =>
          Ok(html.simul.form.create(forms.create(me), teams))
        }
      }
    }

  def create =
    AuthBody { implicit ctx => implicit me =>
      NoLameOrBot {
        implicit val req = ctx.body
        val form         = forms.create(me).bindFromRequest()
        form
          .fold(
            err =>
              apiC.teamsIBelongTo(me) map { teams =>
                BadRequest(html.simul.form.create(err, teams))
              },
            setup =>
              hostCanUseTeam(setup.team, me.id) flatMap {
                case false =>
                  apiC.teamsIBelongTo(me) map { teams =>
                    BadRequest(
                      html.simul.form.create(withTeamError(forms.create(me), setup), teams),
                    )
                  }
                case true =>
                  rateLimitCreation(me, ctx.req) {
                    env.simul.api.create(setup, me) map { simul =>
                      Redirect(routes.Simul.show(simul.id))
                    }
                  } {
                    apiC.teamsIBelongTo(me) map { teams =>
                      rateLimited(
                        html.simul.form.create(
                          form.withGlobalError("tooManySimuls"),
                          teams,
                        ),
                      )
                    }
                  }
              },
          )
      }
    }

  private val CreateLimitPerUser = new lila.memo.RateLimit[lila.user.User.ID](
    credits = 10,
    duration = 24.hour,
    key = "simul.create.user",
  )

  private val CreateLimitPerIP = new lila.memo.RateLimit[lila.common.IpAddress](
    credits = 20,
    duration = 24.hour,
    key = "simul.create.ip",
  )

  private def rateLimitCreation(me: lila.user.User, req: RequestHeader)(
      create: => Fu[Result],
  )(limited: => Fu[Result]): Fu[Result] =
    CreateLimitPerUser(me.id) {
      CreateLimitPerIP(HTTPRequest lastRemoteAddress req) {
        create
      }(limited)
    }(limited)

  // the host must be a member of the restricting team; this also rules out unknown/deleted teams
  private def hostCanUseTeam(teamId: Option[String], hostId: lila.user.User.ID): Fu[Boolean] =
    teamId.fold(fuTrue)(env.team.api.belongsTo(_, hostId))

  private def withTeamError(
      form: play.api.data.Form[lila.simul.SimulForm.Setup],
      setup: lila.simul.SimulForm.Setup,
  ) =
    form.fill(setup).withError("team", "error.unknown")

  // offer the host's teams (also to a mod editing someone else's simul),
  // plus the current team even if the host has left it, so an unrelated edit keeps it
  private def hostTeams(simul: Sim, me: lila.user.User): Fu[List[lila.hub.LightTeam]] =
    (if (simul.hostId == me.id) apiC.teamsIBelongTo(me)
     else env.user.repo.byId(simul.hostId) flatMap { _ ?? apiC.teamsIBelongTo }) flatMap { teams =>
      simul.team.filterNot(id => teams.exists(_.id == id)) match {
        case Some(id) => env.team.api.light(id) dmap { teams ::: _.toList }
        case None     => fuccess(teams)
      }
    }

  def join(id: String, variant: String) =
    Auth { implicit ctx => implicit me =>
      NoLameOrBot {
        env.simul.api.addApplicant(
          id,
          me,
          variant,
          // a deleted/unknown team doesn't restrict joining, as the simul page shows no restriction then
          teamId =>
            env.team.api.belongsTo(teamId, me.id) >>| env.team.api.team(teamId).dmap(_.isEmpty),
        ) inject {
          if (HTTPRequest isXhr ctx.req) Ok(Json.obj("ok" -> true)) as JSON
          else Redirect(routes.Simul.show(id))
        }
      }
    }

  def withdraw(id: String) =
    Auth { implicit ctx => me =>
      env.simul.api.removeApplicant(id, me) inject {
        if (HTTPRequest isXhr ctx.req) Ok(Json.obj("ok" -> true)) as JSON
        else Redirect(routes.Simul.show(id))
      }
    }

  def edit(id: String) =
    Auth { implicit ctx => me =>
      WithEditableSimul(id) { simul =>
        hostTeams(simul, me) map { teams =>
          Ok(html.simul.form.edit(forms.edit(simul), teams, simul))
        }
      }
    }

  def update(id: String) =
    AuthBody { implicit ctx => me =>
      WithEditableSimul(id) { simul =>
        implicit val req = ctx.body
        forms
          .edit(simul)
          .bindFromRequest()
          .fold(
            err =>
              hostTeams(simul, me) map { teams =>
                BadRequest(html.simul.form.edit(err, teams, simul))
              },
            data =>
              // keeping the current team is always fine, even if the host has left it since
              (if (data.team == simul.team) fuTrue
               else hostCanUseTeam(data.team, simul.hostId)) flatMap {
                case false =>
                  hostTeams(simul, me) map { teams =>
                    BadRequest(
                      html.simul.form.edit(withTeamError(forms.edit(simul), data), teams, simul),
                    )
                  }
                case true =>
                  env.simul.api.update(simul.id, data) inject Redirect(routes.Simul.show(id))
              },
          )
      }
    }

  private def AsHost(simulId: Sim.ID)(f: Sim => Fu[Result])(implicit ctx: Context): Fu[Result] =
    env.simul.repo.find(simulId) flatMap {
      case None                                                                    => notFound
      case Some(simul) if ctx.userId.has(simul.hostId) || isGranted(_.ManageSimul) => f(simul)
      case _ => fuccess(Unauthorized)
    }

  private def WithEditableSimul(id: String)(
      f: Sim => Fu[Result],
  )(implicit ctx: Context): Fu[Result] =
    AsHost(id) { sim =>
      if (sim.isStarted) Redirect(routes.Simul.show(sim.id)).fuccess
      else f(sim)
    }
}
