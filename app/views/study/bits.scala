package views.html
package study

import controllers.routes
import play.api.mvc.Call

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.study.StudyPager.Order

object bits {

  def orderSelect(langCode: String, order: Order, active: String, url: (String, String) => Call)(
      implicit ctx: Context,
  ) = {
    val orders =
      if (active == "all") Order.allButOldest
      else if (active startsWith "topic") Order.allWithMine
      else Order.all
    views.html.base.bits.mselect(
      "orders",
      trans.search.sortBy.txt(),
      orders map { o =>
        views.html.base.bits.MselectItem(url(langCode, o.key).url, o.name.txt(), order == o)
      },
    )
  }

  def langSelect(langCode: String, order: Order, url: (String, String) => Call)(implicit
      ctx: Context,
  ) = {
    views.html.base.bits.mselect(
      "langs",
      trans.language.txt(),
      (("all", trans.allLanguages.txt()) :: lila.i18n.LangList.allByLangCodesSorted.toList) map {
        case (code, name) =>
          views.html.base.bits.MselectItem(url(code, order.key).url, name, langCode == code)
      },
    )
  }

  def newForm()(implicit ctx: Context) =
    postForm(cls := "new-study", action := routes.Study.create)(
      submitButton(
        cls      := "button button-green",
        dataIcon := Icons.createNew,
        title    := trans.study.createStudy.txt(),
      ),
    )

  def authLinks(active: String, langCode: String, order: Order)(implicit ctx: Context) = {
    def activeCls(c: String) = cls := (c == active).option("active")
    frag(
      a(activeCls("mine"), href := routes.Study.mine(langCode, order.key))(trans.study.myStudies()),
      a(activeCls("mineMember"), href := routes.Study.mineMember(langCode, order.key))(
        trans.study.studiesIContributeTo(),
      ),
      a(activeCls("minePublic"), href := routes.Study.minePublic(langCode, order.key))(
        trans.study.myPublicStudies(),
      ),
      a(activeCls("minePrivate"), href := routes.Study.minePrivate(langCode, order.key))(
        trans.study.myPrivateStudies(),
      ),
      a(activeCls("mineLikes"), href := routes.Study.mineLikes(langCode, order.key))(
        trans.study.myFavoriteStudies(),
      ),
      a(
        activeCls("postGameStudies"),
        href := routes.Study.minePostGameStudies(langCode, order.key),
      )(
        trans.postGameStudies(),
      ),
    )
  }

  def widget(s: lila.study.Study.WithChaptersAndLiked, tag: Tag = h2)(implicit ctx: Context) =
    frag(
      a(cls := "overlay", href := routes.Study.show(s.study.id.value), title := s.study.name.value),
      div(
        cls := "top",
      )(
        div(
          cls := "study__icon",
        )(
          spriteSvg("study", s.study.icon.getOrElse("study")),
        ),
        div(
          tag(cls := "study-name")(s.study.name.value),
          span(
            !s.study.isPublic option frag(
              iconTag(Icons.lock)(cls := "private", ariaTitle(trans.study.`private`.txt())),
              " ",
            ),
            iconTag(if (s.liked) Icons.heartFull else Icons.heartOutline),
            " ",
            s.study.likes.value,
            " - ",
            usernameOrId(s.study.ownerId),
            " - ",
            s.study.lang.map(l => s"${lila.i18n.LangList.nameByStr(l)} - "),
            momentFromNow(s.study.createdAt),
          ),
        ),
      ),
      div(cls := "body")(
        ol(cls := "chapters")(
          s.chapters.map { name =>
            li(cls := "text", dataIcon := Icons.circleOutline)(name.value)
          },
        ),
        ol(cls := "members")(
          s.study.members.members.values
            .take(4)
            .map { m =>
              li(
                cls      := "text",
                dataIcon := (if (m.canContribute) Icons.person else Icons.view),
              )(usernameOrId(m.id))
            }
            .toList,
        ),
      ),
    )

  def home(studies: List[lila.study.Study.MiniStudy])(implicit ctx: Context) =
    frag(
      studies map { s =>
        a(cls := "slist-light__row", href := routes.Study.show(s.id.value))(
          span(s.name),
          showUsernameById(
            s.ownerId.some,
            withOnline = false,
            withTooltip = false,
            withFlag = false,
            withLink = false,
          ),
          span(dataIcon := Icons.heartFull, cls := "text likes")(s.likes.value),
        )
      },
    )
}
