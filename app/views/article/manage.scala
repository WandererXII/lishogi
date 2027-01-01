package views.html.article

import controllers.routes

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.article.Article

// Panel above an article for its author and the moderators
object manage {

  private val publishFormId = "article-publish"

  def apply(article: Article, langCode: Article.Lang.Code, editable: Boolean)(implicit
      ctx: Context,
  ) = {
    val isMod = isGranted(_.ArticleMod)
    val canPublish = article.state == Article.State.ToPublish &&
      (isMod || isGranted(_.ArticlePublisher))

    div(
      cls := s"article-manage state-${if (article.isSystemPage) "system" else article.state.key}",
    )(
      div(cls := "article-manage__top")(
        status(article),
        div(cls := "article-manage__actions")(
          (isMod && article.published && !article.isSystemPage) option stateForm(
            article,
            Article.State.Draft,
          )(
            submitButton(
              cls   := "button button-empty button-red confirm",
              title := "Take this article offline and move it back to drafts?",
            )("Unpublish"),
          ),
          (article.state == Article.State.ToPublish) option stateForm(article, Article.State.Draft)(
            submitButton(cls := "button button-empty")(trans.article.draft()),
          ),
          (editable && article.translatable) option a(
            href := routes.Article.translate(article.id, langCode),
            cls  := "button button-clear",
          )(trans.article.translateArticle()),
          editable option a(
            href     := routes.Article.edit(article.id, langCode),
            cls      := "button button-clear text",
            dataIcon := Icons.pencil,
          )(trans.article.editArticle()),
          (article.state == Article.State.Draft) option stateForm(
            article,
            Article.State.ToPublish,
          )(
            submitButton(cls := "button button-green")(trans.article.submitForPublishing()),
          ),
          canPublish option stateForm(article, Article.State.Published, publishFormId.some)(
            submitButton(
              cls := "button button-green confirm",
              title := {
                if (article.publishedAt.isEmpty)
                  "Publish this article? The author and their followers will be notified."
                else "Publish this article again?"
              },
            )("Publish"),
          ),
        ),
      ),
      (editable && !article.isSystemPage) option categories(article, isMod),
      (canPublish && isMod) option row(
        label(`for` := "article-boost")("Boost"),
        frag(
          st.input(
            id    := "article-boost",
            name  := "boost",
            tpe   := "number",
            value := article.publishedAt.fold(Article.defaultRankBoost)(_ => article.rankBoost),
            attr("min")  := "0",
            attr("max")  := "365",
            attr("form") := publishFormId,
          ),
          hint("Days added to the publish date when ranking articles on the home page."),
        ),
      ),
      isGranted(_.Admin) option systemKey(article),
    )
  }

  private def status(article: Article)(implicit ctx: Context) = {
    val description: Option[Frag] =
      if (article.isSystemPage) article.systemKey.map(k => k: Frag)
      else
        article.state match {
          case Article.State.Draft     => trans.article.articleIsADraft().some
          case Article.State.ToPublish => trans.article.articleUnderReview().some
          case _                       => none
        }
    div(cls := "article-manage__status")(
      strong(cls := "article-manage__state")(
        if (article.isSystemPage) "System page" else bits.stateName(article.state),
      ),
      description.map(span(_)),
    )
  }

  private def categories(article: Article, isMod: Boolean)(implicit ctx: Context) = {
    val hasOfficial = article.categories.contains(Article.Category.Official)
    row(
      span(trans.article.categories()),
      frag(
        div(
          cls              := "chip-list",
          attr("data-url") := routes.Article.setCategories(article.id),
          attr("data-max") := (Article.Category.MaxPerArticle - (!isMod && hasOfficial).??(1)),
        )(
          Article.Category.all.filter(c => c != Article.Category.Official || isMod) map { c =>
            val selected = article.categories.contains(c)
            button(
              tpe                  := "button",
              cls                  := List("chip" -> true, "selected" -> selected),
              attr("data-categ")   := c.key,
              attr("aria-pressed") := selected.toString,
            )(Article.Category.trans(c))
          },
        ),
        hint(trans.article.maxCategoriesX.pluralSame(Article.Category.MaxPerArticle)),
      ),
    )
  }

  // rarely needed, so folded away unless the article already is a system page
  private def systemKey(article: Article) =
    tag("details")(
      cls := "article-manage__system",
      article.isSystemPage option attr("open").empty,
    )(
      tag("summary")("System page"),
      postForm(cls := "article-manage__row", action := routes.Article.setSystemKey(article.id))(
        label(cls := "article-manage__label", `for` := "article-system-key")("Key"),
        div(cls := "article-manage__field")(
          div(cls := "article-manage__input")(
            st.input(
              id                   := "article-system-key",
              name                 := "systemKey",
              value                := ~article.systemKey,
              placeholder          := "doc-rules",
              attr("autocomplete") := "off",
            ),
            submitButton(cls := "button button-clear")("Save"),
          ),
          hint(
            if (article.isSystemPage) "Clear the key to turn this back into a normal article."
            else
              "Setting a key (help-…, doc-…, page-…) puts the article live as a site page and removes it from the article lists.",
          ),
        ),
      ),
    )

  private def row(name: Frag, field: Frag) =
    div(cls := "article-manage__row")(
      div(cls := "article-manage__label")(name),
      div(cls := "article-manage__field")(field),
    )

  private def hint(text: Frag) = small(cls := "article-manage__hint")(text)

  private def stateForm(
      article: Article,
      state: Article.State,
      formId: Option[String] = none,
  )(button: Frag) =
    postForm(action := routes.Article.setState(article.id), formId.map(id := _))(
      form3.hidden("state", state.key),
      button,
    )
}
