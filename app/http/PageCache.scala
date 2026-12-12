package lila.app
package http

import scala.concurrent.duration._

import play.api.mvc._

import lila.api.Context
import lila.common.HTTPRequest

final class PageCache(cacheApi: lila.memo.CacheApi) {

  private val cache = cacheApi.notLoading[String, Result](16, "pageCache") {
    _.expireAfterWrite(2.seconds).buildAsync()
  }

  def apply(compute: () => Fu[Result])(implicit ctx: Context): Fu[Result] =
    if (
      ctx.isAnon && langs(ctx.lang.code) && defaultPrefs(ctx.req) && !hasCookies(ctx.req) &&
      ctx.req.queryString.removed("lang").isEmpty
    )
      cache.getFuture(cacheKey(ctx), _ => compute())
    else
      compute()

  // everything the page depends on besides the anon defaults checked above:
  // `?lang=` (canonical link), notation from Accept-Language, blind mode cookie
  private def cacheKey(ctx: Context) = {
    val queryLang = ctx.req
      .getQueryString("lang")
      .flatMap(lila.i18n.I18nLangPicker.byQuery)
      .fold("")(l => s"?lang=${lila.i18n.queryLangCode(l)}")
    s"${HTTPRequest actionName ctx.req}(${ctx.lang.code})$queryLang:${ctx.pref.notation}${ctx.blind ?? ":blind"}"
  }

  private def defaultPrefs(req: RequestHeader) =
    lila.pref.RequestPref.fromRequest(req, languageNotation = false) == lila.pref.Pref.default

  private val langs =
    Set("en-US", "en-GB", "ja-JP", "ru-RU", "es-ES", "pt-BR", "fr-FR", "de-DE", "zh-CN", "vi-VN")

  private def hasCookies(req: RequestHeader) =
    lila.security.EmailConfirm.cookie.has(req)
}
