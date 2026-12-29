package controllers

import scala.annotation.nowarn

import play.api.mvc._
import views._

import lila.api.Context
import lila.app._
import lila.coach.CoachProfileForm
import lila.coach.{ Coach => CoachModel }

final class Coach(env: Env) extends LilaController(env) {

  private def api = env.coach.api

  def all(l: Option[String], page: Int) =
    Open { implicit ctx =>
      pageHit
      val lang = l flatMap play.api.i18n.Lang.get
      api.allLanguages flatMap { langCodes =>
        env.coach.pager(lang, page) map { pager =>
          Ok(html.coach.index(pager, lang, langCodes))
        }
      }
    }

  // links from when the list could be sorted
  def sorted(l: String, @nowarn("cat=unused") order: String) =
    Action {
      MovedPermanently(routes.Coach.all(l.some.filter(_ != "all")).url)
    }

  def show(username: String) =
    Open { implicit ctx =>
      OptionFuResult(api find username) { c =>
        WithVisibleCoach(c) {
          env.study.api.publicByIds {
            c.coach.profile.studyIds.map(_.value).map(lila.study.Study.Id.apply)
          } flatMap env.study.pager.withChaptersAndLiking(ctx.me, 4) map { studies =>
            lila.mon.coach.pageView.profile(c.coach.id.value).increment()
            Ok(html.coach.show(c, studies))
          }
        }
      }
    }

  private def WithVisibleCoach(c: CoachModel.WithUser)(f: Fu[Result])(implicit ctx: Context) =
    if (c.coach.isListed || ctx.me.??(c.coach.is) || isGranted(_.Admin)) f
    else notFound

  def edit =
    Secure(_.Coach) { implicit ctx => me =>
      OptionResult(api findOrInit me) { c =>
        Ok(html.coach.edit(c, CoachProfileForm edit c.coach)).noCache
      }
    }

  def editApply =
    SecureBody(_.Coach) { implicit ctx => me =>
      OptionFuResult(api findOrInit me) { c =>
        implicit val req = ctx.body
        CoachProfileForm
          .edit(c.coach)
          .bindFromRequest()
          .fold(
            err => fuccess(BadRequest(html.coach.edit(c, err))),
            data =>
              api.updateProfile(c.coach, data) inject Redirect(routes.Coach.show(c.coach.id.value)),
          )
      }
    }

}
