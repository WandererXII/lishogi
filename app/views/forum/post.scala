package views
package html.forum

import controllers.routes

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.common.String.html.richText
import lila.forum.Post

object post {

  def recent(posts: List[lila.forum.MiniForumPost])(implicit ctx: Context) =
    table(cls := "posts slist slist-compact")(
      posts map { p =>
        val url = routes.ForumPost.redirect(p.postId)
        tr(
          td(cls := "name")(
            a(
              cls      := "text",
              dataIcon := p.isTeam.option(Icons.banner),
              href     := url,
              title    := p.topicName,
            )(
              shorten(p.topicName, 30),
            ),
          ),
          td(cls := "excerpt")(ctx.isAuth option a(href := url)(shorten(p.text, 70))),
          td(momentFromNow(p.createdAt)),
          td(showUsernameById(p.userId, withOnline = false, withTooltip = false)),
        )
      },
    )

  def show(
      categ: lila.forum.Categ,
      topic: lila.forum.Topic,
      post: lila.forum.Post,
      url: String,
      canModCateg: Boolean,
      canReact: Boolean,
  )(implicit ctx: Context) = {
    val canEdit =
      (topic.open || isGranted(_.ModerateForum)) && ctx.me.exists(post.shouldShowEditForm(_))
    st.article(cls := List("forum-post" -> true, "erased" -> post.erased), id := post.number)(
      div(cls := "forum-post__metas")(
        div(cls := s"author${post.userId.exists(topic.userId.has) ?? " author--op"}")(
          authorLink(post = post),
          a(href := url)(
            post.updatedAt
              .map { updatedAt =>
                frag(
                  span(cls := "post-edited")(trans.postEdited(), " "),
                  momentFromNow(updatedAt),
                )
              }
              .getOrElse {
                momentFromNow(post.createdAt)
              },
          ),
          isGranted(_.IpBan) option span(cls := "mod postip")(post.ip),
          canEdit option
            a(cls := "mod edit button button-empty text", dataIcon := Icons.pencil)(trans.edit()),
          canModCateg option a(
            cls      := "mod delete button button-empty button-red",
            href     := routes.ForumPost.delete(categ.slug, post.id),
            dataIcon := Icons.trashBin,
            title    := (if (post.number == 1) trans.deleteTopic else trans.delete).txt(),
            (post.number == 1) option
              (data("confirm") := trans.deleteTopicConfirm.txt()),
          ),
        ),
        a(cls := "anchor", href := url)(s"#${post.number}"),
      ),
      p(cls := "forum-post__message expand-text")(
        if (post.erased) s"<${trans.postErased.txt()}>"
        else richText(post.text),
      ),
      reactions(post, canReact && !post.erased),
      canEdit option
        postForm(cls := "edit-post-form", action := routes.ForumPost.edit(post.id))(
          textarea(
            bits.dataTopic := topic.id,
            name           := "changes",
            cls            := "post-text-area edit-post-box",
            minlength      := 3,
            required,
          )(post.text),
          div(cls := "edit-buttons")(
            a(
              cls   := "edit-post-cancel",
              href  := routes.ForumPost.redirect(post.id),
              style := "margin-left:20px",
            )(
              trans.cancel(),
            ),
            submitButton(cls := "button")(trans.apply()),
          ),
        ),
    )
  }

  def reactions(post: Post, canReact: Boolean)(implicit ctx: Context) = {
    val mine = ctx.me ?? { Post.reactionsOf(~post.reactions, _) }
    div(cls := List("reactions" -> true, "reactions-auth" -> (ctx.isAuth && canReact)))(
      Post.reactionsList.map { r =>
        val users = ~post.reactions.flatMap(_ get r)
        val size  = users.size
        button(
          dataHref := (ctx.isAuth && canReact) option routes.ForumPost
            .react(post.id, r, !mine(r))
            .url,
          cls := List("mine" -> mine(r), "yes" -> (size > 0), "no" -> (size < 1)),
          title := {
            if (size > 0) {
              val who =
                if (size > 10)
                  trans.xAndNbOthers.pluralTxt(size - 8, users take 8 mkString ", ", size - 8)
                else users mkString ", "
              trans.xReactedWithY.txt(who, r)
            } else r
          },
        )(
          img(src := assetUrl(s"images/emoji/$r.png"), alt := r),
          size > 0 option size,
        )
      },
    )
  }
}
