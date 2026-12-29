package controllers

import play.api.libs.json._
import play.api.mvc._
import views._

import lila.api.Context
import lila.app._
import lila.streamer.StreamerForm
import lila.streamer.{ Streamer => StreamerModel }

final class Streamer(
    env: Env,
    apiC: => Api,
) extends LilaController(env) {

  private def api = env.streamer.api

  def index(page: Int) =
    Open { implicit ctx =>
      ctx.noKid ?? {
        pageHit
        val requests = getBool("requests") && isGranted(_.Streamers)
        for {
          liveStreams <- env.streamer.liveStreamApi.all
          live        <- api withUsers liveStreams
          pager       <- env.streamer.pager.notLive(page, liveStreams, requests)
        } yield Ok(html.streamer.index(live, pager, requests))
      }
    }

  def featured = Action.async { implicit req =>
    env.streamer.liveStreamApi.all
      .map { streams =>
        val max      = env.streamer.homepageMaxSetting.get()
        val featured = streams.homepage(max)
        JsonOk {
          featured.streams.map { s =>
            Json.obj(
              "url"               -> routes.Streamer.redirect(s.streamer.id.value).absoluteURL(),
              "usernameWithTitle" -> s.streamer.name.value, // bc
              "username"          -> s.streamer.name.value,
              "status"            -> s.status,
            )
          }
        }
      }
  }

  def live = apiC.ApiRequest { _ => liveJson dmap Api.Data.apply }

  private[controllers] def liveJson: Fu[JsArray] =
    for {
      s     <- env.streamer.liveStreamApi.all
      users <- env.user.lightUserApi asyncManyFallback s.streams.map(_.streamer.userId)
    } yield JsArray {
      (s.streams zip users).map { case (stream, user) =>
        lila.common.LightUser.lightUserWrites.writes(user) ++ lila.streamer.Stream.toJson(stream)
      }
    }

  def show(username: String) =
    Open { implicit ctx =>
      OptionFuResult(api find username) { s =>
        WithVisibleStreamer(s) {
          for {
            sws      <- env.streamer.liveStreamApi of s
            activity <- env.activity.read.recent(sws.user)
          } yield Ok(html.streamer.show(sws, activity))
        }
      }
    }

  def redirect(username: String) =
    Open { implicit ctx =>
      OptionFuResult(api find username) { s =>
        WithVisibleStreamer(s) {
          env.streamer.liveStreamApi of s map { sws =>
            Redirect(sws.redirectToLiveUrl | routes.Streamer.show(username).url)
          }
        }
      }
    }

  def create =
    AuthBody { implicit ctx => me =>
      ctx.noKid ?? {
        NoLame {
          api find me flatMap {
            case None if StreamerModel.canApply(me) || isGranted(_.Streamers) =>
              api.create(me) inject Redirect(routes.Streamer.edit)
            case _ => Redirect(routes.Streamer.edit).fuccess
          }
        }
      }
    }

  private def modData(streamer: StreamerModel)(implicit ctx: Context) =
    isGranted(_.ModLog) ?? {
      env.mod.logApi.userHistory(streamer.userId) zip
        env.user.noteApi.forMod(streamer.userId, withDox = isGranted(_.Doxing)) zip
        env.streamer.api.sameChannels(streamer) map some
    }

  def edit =
    Auth { implicit ctx => _ =>
      AsStreamer { s =>
        env.streamer.liveStreamApi of s flatMap { sws =>
          modData(s.streamer) map { forMod =>
            Ok(html.streamer.edit(sws, StreamerForm userForm sws.streamer, forMod)).noCache
          }
        }
      }
    }

  def editApply =
    AuthBody { implicit ctx => _ =>
      AsStreamer { s =>
        env.streamer.liveStreamApi of s flatMap { sws =>
          implicit val req = ctx.body
          StreamerForm
            .userForm(sws.streamer)
            .bindFromRequest()
            .fold(
              error =>
                modData(s.streamer) map { forMod =>
                  BadRequest(html.streamer.edit(sws, error, forMod))
                },
              data =>
                api.update(sws.streamer, data) inject
                  Redirect(editUrl(sws.streamer)).flashSuccess,
            )
        }
      }
    }

  private def editUrl(streamer: StreamerModel)(implicit ctx: Context) =
    if (ctx.me ?? streamer.is) routes.Streamer.edit.url
    else s"${routes.Streamer.edit}?u=${streamer.userId}"

  def decide(username: String) =
    SecureBody(_.Streamers) { implicit ctx => me =>
      OptionFuResult(api find username) { s =>
        implicit val req = ctx.body
        FormFuResult(StreamerForm.decisionForm)(_ => fuccess("Invalid decision")) { decision =>
          api.approval.decide(s.streamer, decision) flatMap { change =>
            val mod = lila.report.Mod(me)
            if (change.decline) env.mod.logApi.streamerDecline(mod, s.user.id)
            change.list foreach { env.mod.logApi.streamerList(mod, s.user.id, _) }
            val next =
              if (s.streamer.approval.inQueue)
                env.streamer.pager.nextRequestId map {
                  _.fold(s"${routes.Streamer.index()}?requests=1") { id =>
                    s"${routes.Streamer.edit}?u=$id"
                  }
                }
              else fuccess(editUrl(s.streamer))
            next map { Redirect(_).flashSuccess(s"${s.streamer.name}: ${decision.done}") }
          }
        }
      }
    }

  def setTier(username: String) =
    SecureBody(_.Streamers) { implicit ctx => me =>
      OptionFuResult(api find username) { s =>
        implicit val req = ctx.body
        FormFuResult(StreamerForm.tierForm)(_ => fuccess("Invalid tier")) { tier =>
          (tier != s.streamer.approval.tier).?? {
            api.approval.setTier(s.streamer, tier) >>
              env.mod.logApi.streamerTier(lila.report.Mod(me), s.user.id, tier)
          } inject Redirect(editUrl(s.streamer)).flashSuccess
        }
      }
    }

  def approvalRequest =
    AuthBody { implicit ctx => me =>
      NoLame {
        api.approval.request(me) inject Redirect(routes.Streamer.edit)
      }
    }

  private def AsStreamer(f: StreamerModel.WithUser => Fu[Result])(implicit ctx: Context) =
    ctx.me.fold(notFound) { me =>
      if (StreamerModel.canApply(me) || isGranted(_.Streamers))
        api.find(get("u").ifTrue(isGranted(_.Streamers)) | me.id) flatMap {
          _.fold(Ok(html.streamer.edit.create).fuccess)(f)
        }
      else
        Ok(
          html.site.message(lila.i18n.I18nKeys.streamer.tooSoon.txt())(
            lila.i18n.I18nKeys.streamer.notAllowedYet(),
          ),
        ).fuccess
    }

  private def WithVisibleStreamer(s: StreamerModel.WithUser)(f: Fu[Result])(implicit ctx: Context) =
    ctx.noKid ?? {
      if (s.streamer.isListed || ctx.me.??(s.streamer.is) || isGranted(_.Admin)) f
      else notFound
    }
}
