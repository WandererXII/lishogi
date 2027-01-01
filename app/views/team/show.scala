package views.html.team

import controllers.routes
import play.api.libs.json.Json
import views.html.base.bits.metaRow

import lila.api.Context
import lila.app.mashup.TeamInfo
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.common.String.html.richText
import lila.common.paginator.Paginator
import lila.team.Team

object show {

  import trans.team._

  private def canSubscribe(t: Team, info: TeamInfo) = t.enabled && info.mine

  def apply(
      t: Team,
      members: Paginator[lila.common.LightUser],
      info: TeamInfo,
      chatOption: Option[lila.chat.Chat.Mine],
      socketVersion: Option[lila.socket.Socket.SocketVersion],
  )(implicit
      ctx: Context,
  ) =
    bits.layout(
      title = trans.teamNamedX.txt(t.name),
      openGraph = lila.app.ui
        .OpenGraph(
          title = trans.teamNamedX.txt(t.name),
          url = s"$netBaseUrl${routes.Team.show(t.id).url}",
          description = shorten(t.description, 152),
        )
        .some,
      moreJs = (chatOption.isDefined || canSubscribe(t, info)) option moduleJsTag(
        "team",
        Json
          .obj("id" -> t.id)
          .add("socketVersion" -> socketVersion.map(_.value))
          .add("chat" -> chatOption.map { chat =>
            views.html.chat.json(
              chat.chat,
              name = if (t.isChatFor(_.LEADERS)) leadersChat.txt() else trans.chatRoom.txt(),
              timeout = chat.timeout,
              resourceId = lila.chat.Chat.ResourceId(s"team/${chat.chat.id}"),
              localMod = ctx.userId exists t.leaders.contains,
              localProtected = t.leaders,
            )
          }),
      ),
      canonicalPath = lila.common.CanonicalPath(routes.Team.show(t.id)).some,
    ) {
      val enabledOrLeader = t.enabled || info.ledByMe || isGranted(_.ManageTeam)
      main(cls := "team-show")(
        div(cls := "team-show__main box")(
          div(cls := "box__top")(
            h1(t.name),
            div(cls := "box__top__actions")(
              (t.enabled && !info.mine) option frag(
                if (info.requestedByMe && !t.open)
                  frag(
                    strong(cls := "team-show__pending")(beingReviewed()),
                    postForm(action := routes.Team.quit(t.id))(
                      submitButton(cls := "button button-red button-empty confirm")(
                        trans.cancel(),
                      ),
                    ),
                  )
                else ctx.isAuth option joinButton(t),
              ),
              (info.mine && !info.ledByMe) option
                postForm(cls := "quit", action := routes.Team.quit(t.id))(
                  submitButton(cls := "button button-empty button-red confirm")(quitTeam.txt()),
                ),
            ),
          ),
          div(cls := "team-show__desc")(richText(t.description)),
          (t.enabled && info.hasRequests) option
            st.section(cls := "team-show__section team-show__requests")(
              h2(cls := "team-show__section__top")(xJoinRequests.pluralSame(info.requests.size)),
              views.html.team.request.list(info.requests, t.some),
            ),
          (t.enabled && info.tours.nonEmpty) option
            st.section(cls := "team-show__section team-tournaments")(
              h2(cls := "team-show__section__top")(
                a(href := routes.Team.tournaments(t.id))(trans.tournaments(), " »"),
              ),
              table(cls := "slist")(
                tournaments.renderList(
                  info.tours.next ::: info.tours.past.take(5 - info.tours.next.size),
                ),
              ),
            ),
          (t.enabled && ctx.noKid) option
            st.section(cls := "team-show__section team-show__forum")(
              h2(cls := "team-show__section__top")(
                a(href := teamForumUrl(t.id))(trans.forum(), " »"),
              ),
              info.forumPosts.take(10).map { post =>
                a(
                  cls  := "team-show__forum__post",
                  href := routes.ForumPost.redirect(post.postId),
                )(
                  div(cls := "meta")(
                    strong(post.topicName),
                    span(
                      post.userId map usernameOrId,
                      " - ",
                      momentFromNow(post.createdAt),
                    ),
                  ),
                  p(shorten(post.text, 200)),
                )
              },
            ),
          t.enabled option st.section(cls := "team-show__section team-show__members")(
            h2(cls := "team-show__section__top")(teamRecentMembers()),
            div(cls := "userlist infinitescroll")(
              pagerNext(members, np => routes.Team.show(t.id, np).url),
              members.currentPageResults.map { member =>
                div(cls := "paginated")(showUsernameLight(member))
              },
            ),
          ),
        ),
        div(cls := "team-show__side")(
          div(cls := "side-meta team-show__meta")(
            div(cls := "side-meta__head")(
              iconTag(Icons.banner),
              div(cls := "side-meta__setup")(
                if (t.disabled) p(cls := "staff")(teamClosed())
                else p(cls := "setup")(nbMembers.plural(t.nbMembers, t.nbMembers.localize)),
                t.location.map { loc => p(richText(loc)) },
              ),
              ((t.enabled && info.ledByMe) || isGranted(_.ManageTeam)) option a(
                cls      := "side-meta__edit",
                href     := routes.Team.edit(t.id),
                st.title := trans.settings.settings.txt(),
                dataIcon := Icons.gear,
              ),
            ),
            enabledOrLeader option dl(cls := "side-meta__info")(
              metaRow(
                teamLeaders.pluralSame(t.leaders.size),
                fragList(t.leaders.toList.map { l =>
                  showUsernameById(l.some, withOnline = false)
                }),
              ),
            ),
            (t.enabled && info.ledByMe) option st.section(cls := "team-show__tools")(
              a(
                href     := routes.Tournament.teamBattleForm(t.id),
                cls      := "button button-thin button-clear text",
                dataIcon := Icons.trophy,
                st.title := teamBattleOverview.txt(),
              )(teamBattle()),
              a(
                href     := s"${routes.Tournament.form}?team=${t.id}",
                cls      := "button button-thin button-clear text",
                dataIcon := Icons.trophy,
                st.title := teamTournamentOverview.txt(),
              )(teamTournament()),
              a(
                href     := routes.Team.pmAll(t.id),
                cls      := "button button-thin button-clear text",
                dataIcon := Icons.mail,
                st.title := messageAllMembersOverview.txt(),
              )(messageAllMembers()),
            ),
            canSubscribe(t, info) option st.section(
              postForm(
                cls    := "team-show__subscribe",
                action := routes.Team.subscribe(t.id),
              )(
                label(`for` := "team-subscribe")(subscribeToMessages()),
                span(form3.cmnToggle("team-subscribe", "subscribe", checked = info.subscribed)),
              ),
            ),
          ),
          (t.enabled && chatOption.isDefined) option frag(
            views.html.chat.frag,
            views.html.chat.members,
          ),
        ),
      )
    }

  // handle special teams here
  private def joinButton(t: Team)(implicit ctx: Context) =
    postForm(cls := "inline", action := routes.Team.join(t.id))(
      submitButton(cls := "button button-green")(joinTeam()),
    )

}
