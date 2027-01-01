package controllers

import scala.annotation.nowarn

import play.api.libs.json._
import play.api.mvc._
import views._

import lila.api.Context
import lila.app._
import lila.app.templating.Environment.urlOrImageStorageUrl
import lila.article.{ Article => ArticleModel }
import lila.common.ImageStorage.Imgproxy
import lila.common.paginator.Paginator
import lila.common.paginator.PaginatorJson

final class Article(env: Env) extends LilaController(env) {

  private def api   = env.article.api
  private def forms = env.article.forms

  def default(page: Int) = recent("", page)

  def recent(lang: String, page: Int) =
    Open { implicit ctx =>
      val l     = listLang(lang)
      val categ = get("category").flatMap(ArticleModel.Category.byKey)
      env.article.pager.recent(
        l,
        categ,
        page,
      ) flatMap { pag =>
        negotiate(
          html = Ok(html.article.list.recent(pag, l, categ)).fuccess,
          json = apiArticles(pag, l),
        )
      }
    }

  def bestDefault(page: Int) = best("", page)

  private def listLang(lang: String)(implicit ctx: Context): Option[ArticleModel.Lang.Code] =
    if (lang == ArticleModel.Lang.allCode) none
    else lang.some.filter(_.nonEmpty) orElse (ctx.isJapanese option ctx.lang.language)

  def best(lang: String, page: Int) =
    Open { implicit ctx =>
      val l     = listLang(lang)
      val categ = get("category").flatMap(ArticleModel.Category.byKey)
      env.article.pager.best(
        l,
        categ,
        page,
      ) flatMap { pag =>
        negotiate(
          html = Ok(html.article.list.best(pag, l, categ)).fuccess,
          json = apiArticles(pag, l),
        )
      }
    }

  def mineLikes(page: Int) =
    Auth { implicit ctx => me =>
      env.article.pager.mineLikes(me, page) flatMap { pag =>
        negotiate(
          html = Ok(html.article.list.mineLikes(pag)).fuccess,
          json = apiArticles(pag),
        )
      }
    }

  def author(username: String, page: Int) = Open { implicit ctx =>
    env.user.repo.named(username).flatMap {
      _.fold(notFound(ctx)) { author =>
        env.article.pager.byAuthor(
          author,
          showAll = ctx.me.exists(_.id == author.id) || isGranted(_.ArticleMod),
          page,
        ) flatMap { pag =>
          negotiate(
            html = Ok(html.article.list.byAuthor(pag, author, ctx.me)).fuccess,
            json = apiArticles(pag),
          )
        }
      }
    }
  }

  def submitted(page: Int) = Auth { implicit ctx => _ =>
    if (isGranted(_.ArticleMod))
      env.article.pager.waitingForApproval(page) flatMap { pag =>
        negotiate(
          html = Ok(html.article.list.submitted(pag)).fuccess,
          json = apiArticles(pag),
        )
      }
    else notFound
  }

  def system(page: Int) = Auth { implicit ctx => _ =>
    if (isGranted(_.ArticleMod))
      env.article.pager.system(page) flatMap { pag =>
        negotiate(
          html = Ok(html.article.list.system(pag)).fuccess,
          json = apiArticles(pag),
        )
      }
    else notFound
  }

  private def MaxDrafts(res: => Fu[Result])(implicit ctx: Context): Fu[Result] =
    ctx.me ?? { me => api.countUnpublishedByAuthor(me.id) } flatMap { nb =>
      if (nb >= ArticleModel.maxDrafts)
        negotiate(
          html = BadRequest(views.html.site.message.tooManyDrafts(ArticleModel.maxDrafts)).fuccess,
          json = BadRequest(jsonError("You have too many unpublished drafts")).fuccess,
        )
      else res
    }

  def form = Auth { implicit ctx => _ =>
    NoLameOrBot {
      MaxDrafts(
        Ok(html.article.form.create(forms.create(ArticleModel.Lang.toLangCode(ctx.lang)))).fuccess,
      )
    }
  }

  def create =
    AuthBody { implicit ctx => implicit me =>
      NoLameOrBot {
        MaxDrafts {
          implicit val req = ctx.body
          forms.contentSetup
            .bindFromRequest()
            .fold(
              err => BadRequest(html.article.form.create(err)).fuccess,
              setup => {
                api.create(setup, me.id) map { id =>
                  Redirect(routes.Article.show(id, setup.langCode, setup.slug))
                }
              },
            )
        }
      }
    }

  def translate(id: String, lang: String) =
    Auth { implicit ctx => _ =>
      AsAuthorOrMod(id, editableOnly = true) { art =>
        (art.translations.get(lang) ?? { content =>
          Ok(html.article.form.translate(forms.translate(content), art, lang))
        }).fuccess
      }
    }

  def translateApply(id: String, lang: String) =
    AuthBody { implicit ctx => _ =>
      AsAuthorOrMod(id, editableOnly = true) { art =>
        implicit val req = ctx.body
        forms.contentSetup
          .bindFromRequest()
          .fold(
            err => BadRequest(html.article.form.translate(err, art, lang)).fuccess,
            setup =>
              if (!art.translatable || art.langCodes.contains(setup.langCode))
                BadRequest(
                  html.article.form.translate(
                    forms.contentSetup.fill(setup).withError("langCode", "error.invalid"),
                    art,
                    lang,
                  ),
                ).fuccess
              else
                api.update(id, setup) inject Redirect(
                  routes.Article.show(id, setup.langCode, setup.slug),
                ),
          )
      }
    }

  def edit(id: String, lang: String) =
    Auth { implicit ctx => _ =>
      AsAuthorOrMod(id, editableOnly = true) { art =>
        (art.translations.get(lang) ?? { content =>
          Ok(html.article.form.edit(forms.edit(lang, content), art, lang))
        }).fuccess
      }
    }

  def editApply(id: String, lang: String) =
    AuthBody { implicit ctx => _ =>
      AsAuthorOrMod(id, editableOnly = true) { art =>
        implicit val req = ctx.body
        forms.contentSetup
          .bindFromRequest()
          .fold(
            err => BadRequest(html.article.form.edit(err, art, lang)).fuccess,
            setup =>
              if (!art.langCodes.contains(lang)) notFound
              else
                api.update(id, setup.copy(langCode = lang)) inject Redirect(
                  routes.Article.show(id, lang, setup.slug),
                ),
          )
      }
    }

  def deleteArticle(id: String) =
    Auth { implicit ctx => _ =>
      AsAuthorOrMod(id) { art =>
        api.delete(art.id) >> negotiate(
          html = Redirect(routes.Article.author(art.author, 1)).flashSuccess.fuccess,
          json = jsonOkResult.fuccess,
        )
      }
    }

  def deleteLang(id: String, lang: String) =
    Auth { implicit ctx => _ =>
      AsAuthorOrMod(id) { art =>
        if (art.langCodes.size > 1)
          api.deleteLang(art.id, lang) >> negotiate(
            html = redirectToShow(art, art.langCodes - lang).flashSuccess.fuccess,
            json = jsonOkResult.fuccess,
          )
        else BadRequest.fuccess
      }
    }

  def setState(id: String) =
    AuthBody { implicit ctx => me =>
      AsAuthorOrMod(id) { art =>
        val lang          = ArticleModel.Lang.resolve(art.langCodes, ctx.lang)
        implicit val body = ctx.body
        env.article.forms.state
          .bindFromRequest()
          .fold(
            _ => BadRequest.fuccess,
            { case (stateKey, boost) =>
              val isMod = isGranted(_.ArticleMod)

              val actionOpt: Option[Funit] =
                if (stateKey == ArticleModel.State.Published.key && isMod)
                  Some(publishAndDiscuss(id, me.id, boost | ArticleModel.defaultRankBoost))
                else if (
                  stateKey == ArticleModel.State.Published.key && isGranted(_.ArticlePublisher)
                )
                  Some(publishAndDiscuss(id, me.id, ArticleModel.defaultRankBoost))
                else if (stateKey == ArticleModel.State.ToPublish.key && (!art.published || isMod))
                  Some(api.submitForPublishing(id))
                else if (stateKey == ArticleModel.State.Draft.key && (!art.published || isMod))
                  Some(api.draft(id))
                else
                  None

              actionOpt match {
                case Some(action) =>
                  action >> Redirect(routes.Article.show(id, lang, art.slug(lang))).fuccess
                case None => Unauthorized.fuccess
              }
            },
          )
      }
    }
  def setCategories(id: String) =
    AuthBody { implicit ctx => _ =>
      AsAuthorOrMod(id, editableOnly = true) { art =>
        if (art.editable || isGranted(_.ArticleMod)) {
          val isMod = isGranted(_.ArticleMod)
          val requested =
            get("categs").toList
              .flatMap(_.split(','))
              .flatMap(ArticleModel.Category.byKey)
              .filter(c => c != ArticleModel.Category.Official || isMod)
          // keep a mod-set Official, first so the limit keeps it
          val categs =
            if (!isMod && art.categories.contains(ArticleModel.Category.Official))
              ArticleModel.Category.Official :: requested
            else requested
          JsonOk(api.setCategories(id, categs).map(_.map(_.key)))
        } else Unauthorized.fuccess
      }
    }

  def setSystemKey(id: String) =
    AuthBody { implicit ctx => _ =>
      if (isGranted(_.Admin))
        OptionFuResult(api.byId(id)) { art =>
          implicit val body = ctx.body
          env.article.forms.systemKey
            .bindFromRequest()
            .fold(
              _ => BadRequest.fuccess,
              systemKey =>
                api.setSystemKey(id, systemKey) map {
                  case true => redirectToShow(art, art.langCodes).flashSuccess
                  case false =>
                    redirectToShow(art, art.langCodes)
                      .flashFailure(s"System key '$systemKey' is already used by another article")
                },
            )
        }
      else Unauthorized.fuccess
    }

  def like(id: String) = Auth { implicit ctx => me =>
    NoLameOrBot {
      JsonOptionOk {
        // shadowbanned: show the stored count, don't record the like
        if (me.marks.troll) api.byId(id).map(_.filter(_.likeableBy(me.id)).map(_.likes))
        else api.like(id, me.id, getBool("v"))
      }
    }
  }

  private val discussCategSlug = lila.forum.Categ.articlesId

  private def publishAndDiscuss(id: ArticleModel.ID, by: lila.user.User.ID, boost: Int): Funit =
    api.publish(id, by, boost) flatMap {
      _.filterNot(_.isSystemPage) ?? { art =>
        makeDiscussTopic(art).recover { case e: Exception =>
          lila.log("article").warn(s"Discuss topic for $id", e)
        }
      }
    }

  private def makeDiscussTopic(art: ArticleModel): Funit =
    env.forum.categRepo.bySlug(discussCategSlug) flatMap {
      _ ?? { categ =>
        env.forum.topicApi.makeArticleDiscuss(
          categ = categ,
          slug = art.id,
          name = art.title(
            ArticleModel.Lang.resolve(art.langCodes, ArticleModel.Lang.defaultCode),
          ),
          url = s"${env.net.baseUrl}${routes.Article.showRedirect(art.id)}",
        )
      }
    }

  def discuss(id: String) =
    Open { implicit ctx =>
      def toTopic(categ: String, topic: String) =
        negotiate(
          html = Redirect(routes.ForumTopic.show(categ, topic)).fuccess,
          json = JsonOk(Json.obj("categ" -> categ, "topic" -> topic)).fuccess,
        )
      env.forum.topicRepo.byTree(discussCategSlug, id) flatMap {
        case Some(topic) => toTopic(topic.categId, topic.slug)
        case _ =>
          api.byId(id) flatMap {
            // fallback for articles published before topics were made on publish
            case Some(art) if art.published && !art.isSystemPage =>
              if (ctx.isAuth) makeDiscussTopic(art) >> toTopic(discussCategSlug, art.id)
              else authenticationFailed
            case _ => negotiate(html = NotFound.fuccess, json = notFoundJson())
          }
      }
    }

  def show(id: String, lang: String, @nowarn("cat=unused") slug: String) =
    Open { implicit ctx =>
      api.byIdWithLiked(id, ctx.userId) flatMap {
        case Some((art, liked))
            if (
              art.langCodes.contains(lang) &&
                ((art.state == ArticleModel.State.Published && !art.isSystemPage) || authorOrMod(
                  art,
                ))
            ) =>
          negotiate(
            html = Ok(html.article.show(art, api.renderMarkdown(art, lang), lang, liked)).fuccess,
            json = env.user.lightUserApi.preloadOne(art.author) inject
              JsonOk(env.article.jsonView(art, lang, liked, imageUrl(1280, 720))),
          )
        case _ => notFound
      }
    }

  def showRedirect(id: String) =
    Open { implicit ctx =>
      OptionFuRedirect(api.byId(id)) { art =>
        val lang = ArticleModel.Lang.resolve(art.langCodes, ctx.lang)
        fuccess(routes.Article.show(id, lang, art.slug(lang)))
      }
    }

  val thanks     = helpDocument("thanks")
  val contribute = helpDocument("contribute")
  val about      = helpDocument("about")
  val tos        = helpDocument("tos")
  val privacy    = helpDocument("privacy")
  val donations  = helpDocument("donations")

  private def helpDocument(key: String) =
    Open { implicit ctx =>
      pageHit
      OptionOk(api.bySystemKey(s"help-$key")) {
        case art => {
          val lang = ArticleModel.Lang.resolve(art.langCodes, ctx.lang)
          val r    = api.renderMarkdown(art, lang)
          views.html.site.help.article(key, art, r, lang)
        }
      }
    }

  def documentation(key: String) =
    Open { implicit ctx =>
      pageHit
      api.bySystemKey(s"doc-$key") flatMap {
        case Some(art) =>
          val lang = ArticleModel.Lang.resolve(art.langCodes, ctx.lang)
          val r    = api.renderMarkdown(art, lang)
          Ok(views.html.site.documentation.article(key, art, r, lang)).fuccess
        case None if key == "rules" => Ok(views.html.site.documentation.emptyRules).fuccess
        case None                   => notFound
      }
    }

  def friendlySites =
    Open { implicit ctx =>
      pageHit
      OptionOk(api.bySystemKey("friendly-sites")) {
        case art => {
          views.html.site.help.friendlySites(api.renderMarkdown(art, ArticleModel.Lang.defaultCode))
        }
      }
    }

  def page(key: String) =
    Open { implicit ctx =>
      pageHit
      OptionOk(api.bySystemKey(s"page-${key}")) {
        case art => {
          val lang = ArticleModel.Lang.resolve(art.langCodes, ctx.lang)
          val r    = api.renderMarkdown(art, lang)
          views.html.site.page(key, art, r, lang)
        }
      }
    }

  def blogBc(idOrUid: String) =
    Open { implicit ctx =>
      OptionFuRedirect(api.byBlogIdOrUid(idOrUid)) { art =>
        val lang = ArticleModel.Lang.resolve(art.langCodes, ctx.lang)
        fuccess(routes.Article.show(art.id, lang, art.slug(lang)))
      }
    }

  // straight to the article: a flash message doesn't survive the extra redirect of showRedirect
  private def redirectToShow(art: ArticleModel, langCodes: Set[ArticleModel.Lang.Code])(implicit
      ctx: Context,
  ): Result = {
    val lang = ArticleModel.Lang.resolve(langCodes, ctx.lang)
    Redirect(routes.Article.show(art.id, lang, art.slug(lang)))
  }

  private def authorOrMod(article: ArticleModel)(implicit ctx: Context): Boolean =
    isGranted(_.ArticleMod) || (!article.isSystemPage && ctx.userId.has(article.author))

  private def AsAuthorOrMod(
      id: ArticleModel.ID,
      editableOnly: Boolean = false,
  )(f: ArticleModel => Fu[Result])(implicit ctx: Context): Fu[Result] =
    api.byId(id) flatMap {
      case None => notFound
      case Some(art)
          if authorOrMod(art) && (!editableOnly || art.editable || isGranted(_.ArticleMod)) =>
        f(art)
      case _ => fuccess(Unauthorized)
    }

  private def apiArticles(
      pager: Paginator[ArticleModel.Preview],
      listLang: Option[ArticleModel.Lang.Code] = none,
  )(implicit ctx: Context) = {
    val desired = listLang | ArticleModel.Lang.toLangCode(ctx.lang)
    env.user.lightUserApi.preloadMany(pager.currentPageResults.map(_.author)) inject Ok(
      Json.obj(
        "paginator" -> PaginatorJson(pager mapResults { p =>
          env.article.jsonView.pagerData(
            p,
            ArticleModel.Lang.resolve(p.langCodes, desired),
            imageUrl(560, 315),
          )
        }),
      ),
    )
  }

  private def imageUrl(width: Int, height: Int)(image: String) =
    urlOrImageStorageUrl(image, Imgproxy.opts(width, height, quality = 80).some)

}
