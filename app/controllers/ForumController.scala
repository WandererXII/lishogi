package controllers

import play.api.data.Form
import play.api.mvc._

import lila.api.Context
import lila.app._
import lila.forum
import lila.i18n.I18nKey
import lila.i18n.{ I18nKeys => trans }

private[controllers] trait ForumController extends forum.Granter { self: LilaController =>

  protected def categApi = env.forum.categApi
  protected def topicApi = env.forum.topicApi
  protected def postApi  = env.forum.postApi
  protected def forms    = env.forum.forms
  protected def jsonView = env.forum.jsonView

  protected def teamCache = env.team.cached

  protected def userBelongsToTeam(teamId: String, userId: String): Fu[Boolean] =
    env.team.api.belongsTo(teamId, userId)

  protected def userOwnsTeam(teamId: String, userId: String): Fu[Boolean] =
    env.team.api.leads(teamId, userId)

  protected def CategGrantWrite[A <: Result](
      categSlug: String,
  )(a: => Fu[A])(implicit ctx: Context): Fu[Result] =
    isGrantedWrite(categSlug) flatMap { granted =>
      if (granted) a
      else refused(Forbidden, trans.cannotPostToCategory)
    }

  protected def refused(status: Status, reason: I18nKey)(implicit ctx: Context): Fu[Result] =
    negotiate(
      html = status(reason.txt()).fuccess,
      json = status(jsonError(reason.txt())).fuccess,
    )

  protected def tooManyPosts(implicit ctx: Context): Fu[Result] =
    negotiate(
      html = rateLimitedFu,
      json = rateLimited(jsonError(trans.tooManyRequests.txt())).fuccess,
    )

  protected def postFormError(form: Form[_])(implicit ctx: Context): Fu[Result] = {
    val error = form.errors.headOption.map { e =>
      if (e.key endsWith "text") textLengthError
      else if (e.key.endsWith("gameId") || e.key.endsWith("move")) trans.`captcha.fail`.txt()
      else lila.i18n.Translator.txt.literal(e.message, e.args, ctx.lang)
    }
    BadRequest(jsonError(~error)).fuccess
  }

  protected def textLengthError(implicit ctx: Context): String =
    trans.postLengthXToY.txt(3, forum.ForumForm.maxTextLength)

  protected def CategGrantMod[A <: Result](
      categSlug: String,
  )(a: => Fu[A])(implicit ctx: Context): Fu[Result] =
    isGrantedMod(categSlug) flatMap { granted =>
      if (granted | isGranted(_.ModerateForum)) a
      else fuccess(Forbidden(lila.i18n.I18nKeys.cannotPostToCategory.txt()))
    }
}
