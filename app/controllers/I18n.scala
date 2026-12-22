package controllers

import play.api.data.Forms._
import play.api.data._
import play.api.libs.json.Json

import lila.app._
import lila.common.HTTPRequest

final class I18n(env: Env) extends LilaController(env) {

  private def toLang = lila.i18n.I18nLangPicker.byStr _

  private val form = Form(single("lang" -> text.verifying { code =>
    toLang(code).isDefined
  }))

  def select =
    OpenBody { implicit ctx =>
      implicit val req = ctx.body
      form
        .bindFromRequest()
        .fold(
          _ => notFound,
          code => {
            val lang = toLang(code).getOrElse(lila.i18n.defaultLang)
            ctx.me.filterNot(_.lang contains lang.code).?? {
              env.user.repo.setLang(_, lang)
            } >> negotiate(
              html = {
                val redir = Redirect {
                  HTTPRequest.referer(ctx.req).fold(routes.Lobby.home.url) { str =>
                    try {
                      val pageUrl = new java.net.URI(str).parseServerAuthority().toURL()
                      val path    = pageUrl.getPath
                      val query = Option(pageUrl.getQuery)
                        .??(_.split('&').toList)
                        .filterNot(p => p == "lang" || p.startsWith("lang="))
                        .mkString("&")
                      if (query.isEmpty) path else s"$path?$query"
                    } catch {
                      case _: Exception => routes.Lobby.home.url
                    }
                  }
                }
                if (ctx.isAnon) redir.withCookies(env.lilaCookie.session("lang", lang.code))
                else redir
              }.fuccess,
              json = Ok(Json.obj("lang" -> lang.code)).fuccess,
            )
          },
        )
    }
}
