package views.html.article

import controllers.routes

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.article.Article

object show {

  def apply(
      article: Article,
      rendered: String,
      langCode: Article.Lang.Code,
      liked: Boolean,
  )(implicit ctx: Context) = {
    val isAuthor      = !article.isSystemPage && ctx.me.exists(_.id == article.author)
    val isMod         = isGranted(_.ArticleMod)
    val isAuthorOrMod = isAuthor || isMod
    val editable      = (isAuthor && article.editable) || isMod
    val likesDisabled = !ctx.me.exists(u => article.likeableBy(u.id))

    views.html.base.layout(
      title = article.title(langCode),
      moreCss = cssTag("misc.article.show"),
      moreJs = frag(jsTag("misc.expand-text"), jsTag("misc.article-show")),
      openGraph = lila.app.ui
        .OpenGraph(
          `type` = "article",
          image = article
            .image(langCode)
            .map(
              urlOrImageStorageUrl(
                _,
                lila.common.ImageStorage.Imgproxy.opts(width = 1200, height = 630).some,
              ),
            ),
          title = article.title(langCode),
          url =
            s"$netBaseUrl${routes.Article.show(article.id, langCode, article.slug(langCode)).url}",
          description = article.intro(langCode),
        )
        .some,
      csp = defaultCsp.withTwitter.some,
    )(
      main(cls := "page-menu")(
        bits.menu(article.id),
        div(
          cls := List(
            "article page-menu__content box" -> true,
            "official" -> article.categories.contains(Article.Category.Official),
            "no-likes" -> likesDisabled,
          ),
        )(
          isAuthorOrMod option manage(article, langCode, editable),
          article
            .image(langCode) map { img =>
            st.img(
              src := (urlOrImageStorageUrl(
                img,
                lila.common.ImageStorage.Imgproxy
                  .opts(
                    width = 1920,
                    height = 1080,
                    quality = 100,
                  )
                  .some,
              )),
            )
          },
          h1(lang := langCode)(article.title(langCode)),
          div(cls := "meta-headline")(
            div(cls := "meta")(
              span(cls := "text", dataIcon := Icons.person)(
                showUsernameById(article.author.some, withOnline = false),
              ),
              article.translator(langCode) map { t =>
                span(cls := "text translator")(s"${trans.article.translator.txt()}: $t")
              },
              !article.isSystemPage option a(
                cls                := "text like-button",
                attr("data-liked") := liked.toString,
                dataIcon           := (if (liked) Icons.heartFull else Icons.heartOutline),
              )(article.likes),
              span(cls := "text", dataIcon := Icons.clock)(
                semanticDate(article.publishedAt.getOrElse(article.updatedAt)),
              ),
              div(cls := "langs")(
                article.translations.toSeq.map { case (lc, c) =>
                  a(
                    cls  := s"lang-alt${(langCode == lc) ?? " selected"}",
                    href := s"${routes.Article.show(article.id, lc, c.slug)}",
                    (langCode == lc) option (attr("aria-current") := "true"),
                  )(lila.i18n.LangList.nameByStr(lc))
                },
              ),
              (ctx.isAuth && !article.isSystemPage) option a(
                cls      := "report",
                href     := s"${routes.Report.form}?username=${article.author}",
                dataIcon := Icons.warning,
                title    := trans.reportXToModerators.txt(article.author),
              ),
            ),
          ),
          (!editable && !article.isSystemPage && article.categories.nonEmpty) option div(
            cls := "chip-list",
          )(
            article.categories.map { c =>
              a(
                cls  := "chip",
                href := addQueryParameter(routes.Article.default().url, "category", c.key),
              )(Article.Category.trans(c))
            },
          ),
          div(cls := "intro", lang := langCode)(
            article.intro(langCode),
          ),
          div(cls := "body expand-text", lang := langCode)(
            raw(rendered),
          ),
          !article.isSystemPage option div(cls := "footer")(
            div(cls := "buttons")(
              button(
                cls                := "text button button-clear like-button",
                attr("data-liked") := liked.toString,
                dataIcon           := (if (liked) Icons.heartFull else Icons.heartOutline),
              )(article.likes),
              ctx.noKid option {
                if (article.published)
                  a(
                    href     := routes.Article.discuss(article.id),
                    cls      := "button text discuss",
                    dataIcon := Icons.talkAlt,
                  )(trans.article.discuss())
                else
                  button(
                    cls      := "button text discuss disabled",
                    dataIcon := Icons.talkAlt,
                    disabled,
                  )(trans.article.discuss())
              },
            ),
            a(cls := "donate", href := routes.Plan.index)(
              trans.begForDonations(),
            ),
          ),
        ),
      ),
    )
  }
}
