package controllers

import play.api.data.Forms._
import play.api.data._
import play.api.mvc.Result
import views._

import lila.api.Context
import lila.app._
import lila.report.Reporter
import lila.report.Room
import lila.report.Suspect
import lila.report.{ Mod => AsMod }
import lila.report.{ Report => ReportModel }
import lila.user.{ User => UserModel }

final class Report(
    env: Env,
    userC: => User,
) extends LilaController(env) {

  private def api = env.report.api

  def list =
    Secure(_.SeeReport) { implicit ctx => me =>
      if (env.streamer.liveStreamApi.isStreaming(me.id) && !getBool("force"))
        fuccess(Forbidden(html.site.message.streamingMod))
      else renderList(env.report.modFilters.get(me).fold("all")(_.key))
    }

  def listWithFilter(room: String) =
    Secure(_.SeeReport) { implicit ctx => me =>
      env.report.modFilters.set(me, Room(room))
      renderList(room)
    }

  private def canSeeComm(implicit ctx: Context) = isGranted(_.Shadowban)

  private def canHandle(report: ReportModel)(implicit ctx: Context) =
    !report.isComm || canSeeComm

  protected[controllers] def getCounts(implicit ctx: Context) =
    api.countOpenByRooms(canSeeComm) zip
      env.streamer.api.approval.countRequests zip
      env.appeal.api.countUnread zip
      env.puzzle.api.report.countUnclosed

  private def renderList(room: String)(implicit ctx: Context) =
    api.openAndRecentWithFilter(12, Room(room), canSeeComm) zip
      getCounts flatMap { case (reports, (((counts, streamers), appeals), puzzles)) =>
        (env.user.lightUserApi preloadMany reports.flatMap(_.userIds)) inject
          Ok(html.report.list(reports, room, counts, streamers, appeals, puzzles))
      }

  def next(after: Option[String]) =
    Secure(_.SeeReport) { implicit ctx => me =>
      isGranted(_.UserSpy) ?? api.nextSuspect(
        after.map(UserModel.normalize),
        env.report.modFilters get me,
        canSeeComm,
      ) map {
        _.fold(redirectToList(me)) { userId =>
          Redirect(s"${routes.User.show(userId)}?mod")
        }
      }
    }

  def process(id: String) = handleOne(id)(me => api.processOne(AsMod(me), _))

  def xfiles(id: String) = handleOne(id)(_ => api.moveToXfiles)

  def reopen(id: String) = handleOne(id)(_ => api.reopen)

  def processMany(username: String) =
    SecureBody(_.SeeReport) { implicit ctx => me =>
      implicit def req = ctx.body
      val ids          = ~Form(single("ids" -> text)).bindFromRequest().value
      OptionFuResult(api getSuspect username) { suspect =>
        api.processMany(AsMod(me), suspect, ids.split(',').toList, canSeeComm) >>
          handled(me, suspect.user.id)
      }
    }

  private def handleOne(id: String)(f: UserModel => ReportModel => Funit) =
    Secure(_.SeeReport) { implicit ctx => me =>
      OptionFuResult(api byId id) { report =>
        if (canHandle(report)) f(me)(report) >> handled(me, report.user)
        else authorizationFailed
      }
    }

  private def handled(me: UserModel, username: String)(implicit ctx: Context): Fu[Result] =
    userC.modZoneActionsOr(username)(redirectToList(me))

  private def redirectToList(me: UserModel) =
    Redirect(routes.Report.listWithFilter(env.report.modFilters.get(me).fold("all")(_.key)))

  def form =
    Auth { implicit ctx => _ =>
      get("username") ?? env.user.repo.named flatMap { user =>
        env.report.forms.createWithCaptcha map { case (form, captcha) =>
          Ok(html.report.form(form, user, captcha))
        }
      }
    }

  def create =
    AuthBody { implicit ctx => implicit me =>
      implicit val req = ctx.body
      env.report.forms.create
        .bindFromRequest()
        .fold(
          err =>
            get("username") ?? env.user.repo.named flatMap { user =>
              env.report.forms.anyCaptcha map { captcha =>
                BadRequest(html.report.form(err, user, captcha))
              }
            },
          data =>
            if (data.user.id == me.id || data.user.id == UserModel.lishogiId) notFound
            else
              api.create(data, Reporter(me)) inject
                Redirect(routes.Report.thanks(data.user.name)),
        )
    }

  def flag =
    AuthBody { implicit ctx => implicit me =>
      implicit val req = ctx.body
      env.report.forms.flag
        .bindFromRequest()
        .fold(
          _ => BadRequest.fuccess,
          data =>
            env.user.repo named data.username flatMap {
              _ ?? { user =>
                if (user == me) BadRequest.fuccess
                else api.commFlag(Reporter(me), Suspect(user), data.resource, data.text) inject Ok
              }
            },
        )
    }

  def thanks(reported: String) =
    Auth { implicit ctx => me =>
      env.relation.api.fetchBlocks(me.id, UserModel normalize reported) map { blocked =>
        html.report.thanks(reported, blocked)
      }
    }
}
