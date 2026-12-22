package controllers

import play.api.mvc.AnyContentAsFormUrlEncoded
import views._

import lila.api.BodyContext
import lila.api.Context
import lila.app._
import lila.common.HTTPRequest
import lila.report.Reporter
import lila.report.Room
import lila.report.Suspect
import lila.report.{ Mod => AsMod }
import lila.report.{ Report => ReportModel }
import lila.user.{ User => UserModel }

final class Report(
    env: Env,
    userC: => User,
    modC: => Mod,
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
        (env.user.lightUserApi preloadMany reports.flatMap(_.report.userIds)) inject
          Ok(html.report.list(reports, room, counts, streamers, appeals, puzzles))
      }

  def inquiry(id: String) =
    Auth { implicit ctx => me =>
      if (isGranted(_.SeeReport))
        api byId id flatMap { report =>
          if (report.exists(r => r.inquiry.isEmpty && !canHandle(r))) authorizationFailed
          else
            api.inquiries.toggle(AsMod(me), id, reopen = getBool("reopen")) map { newInquiry =>
              newInquiry.fold(Redirect(routes.Report.list))(onInquiryStart)
            }
        }
      else if (isGranted(_.Appeals))
        // appeals-only mods can only release their own inquiry, by suspect id (appeal page)
        api.inquiries.ofModId(me.id) flatMap {
          case Some(current) if current.user == id =>
            api.inquiries.toggle(AsMod(me), current.id) inject Redirect(routes.Appeal.queue)
          case _ => authorizationFailed
        }
      else authorizationFailed
    }

  private def onInquiryStart(inquiry: ReportModel)(implicit ctx: Context) =
    inquiry.room match {
      case Room.Comm if isGranted(_.ViewPrivateComms) =>
        Redirect(routes.Mod.communicationPrivate(inquiry.user))
      case Room.Comm => Redirect(routes.Mod.communicationPublic(inquiry.user))
      case _         => modC.redirect(inquiry.user)
    }

  protected[controllers] def onInquiryClose(
      inquiry: Option[ReportModel],
      me: UserModel,
      goTo: Option[Suspect],
      force: Boolean = false,
  )(implicit ctx: BodyContext[_]) = {
    goTo.ifTrue(HTTPRequest isXhr ctx.req) match {
      case Some(suspect) => userC.renderModZoneActions(suspect.user.username)
      case None =>
        val dataOpt = ctx.body.body match {
          case AnyContentAsFormUrlEncoded(data) => data.some
          case _                                => none
        }
        inquiry match {
          case None =>
            goTo.fold(Redirect(routes.Report.list).fuccess) { s =>
              userC.modZoneOrRedirect(s.user.username)
            }
          case Some(prev) =>
            def thenGoTo =
              dataOpt.flatMap(_ get "then").flatMap(_.headOption) flatMap {
                case "back"    => HTTPRequest referer ctx.req
                case "profile" => modC.userUrl(prev.user, mod = true).some
                case url       => url.some
              }
            thenGoTo match {
              case Some(url) => api.inquiries.toggle(AsMod(me), prev.id) inject Redirect(url)
              case _ =>
                def redirectToList = Redirect(routes.Report.listWithFilter(prev.room.key))
                if (dataOpt.flatMap(_ get "next").exists(_.headOption contains "1"))
                  api.inquiries.toggleNext(AsMod(me), prev.room, canSeeComm) map {
                    _.fold(redirectToList)(onInquiryStart)
                  }
                else if (force) fuccess(redirectToList)
                else
                  api.inquiries.toggle(AsMod(me), prev.id) map {
                    _.fold(redirectToList)(onInquiryStart)
                  }
            }
        }
    }
  }

  def process(id: String) =
    SecureBody(_.SeeReport) { implicit ctx => me =>
      api byId id flatMap { inquiry =>
        if (inquiry.exists(!canHandle(_))) authorizationFailed
        else api.process(AsMod(me), id) >> onInquiryClose(inquiry, me, none, force = true)
      }
    }

  def xfiles(id: String) =
    SecureBody(_.SeeReport) { implicit ctx => me =>
      api byId id flatMap { inquiry =>
        if (inquiry.exists(!canHandle(_))) authorizationFailed
        else {
          // already there: the next report of that room could be this one again
          val movedFrom = inquiry.filter(_.room != Room.Xfiles)
          api.moveToXfiles(id) >> onInquiryClose(movedFrom, me, none, force = true)
        }
      }
    }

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
