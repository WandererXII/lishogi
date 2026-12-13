package views.html.team

import controllers.routes
import play.api.libs.json.Json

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
      main(
        cls := "team-show box",
        socketVersion.map { v =>
          data("socket-version") := v.value
        },
      )(
        div(cls := "box__top")(
          h1(cls := "text", dataIcon := Icons.banner)(t.name),
          div(
            if (t.disabled) span(cls := "staff")(teamClosed())
            else nbMembers.plural(t.nbMembers, strong(t.nbMembers.localize)),
          ),
        ),
        div(cls := "team-show__content")(
          div(cls := "team-show__content__col1")(
            enabledOrLeader option st.section(cls := "team-show__meta")(
              p(
                teamLeaders.pluralSame(t.leaders.size),
                ": ",
                fragList(t.leaders.toList.map { l =>
                  showUsernameById(l.some)
                }),
              ),
            ),
            (t.enabled && chatOption.isDefined) option frag(
              views.html.chat.frag,
              views.html.chat.members,
            ),
            div(cls := "team-show__actions")(
              (t.enabled && !info.mine) option frag(
                if (info.requestedByMe && !t.open)
                  frag(
                    strong(beingReviewed()),
                    postForm(action := routes.Team.quit(t.id))(
                      submitButton(cls := "button button-red button-empty confirm")(trans.cancel()),
                    ),
                  )
                else ctx.isAuth option joinButton(t),
              ),
              canSubscribe(t, info) option {
                postForm(
                  cls    := "team-show__subscribe form3",
                  action := routes.Team.subscribe(t.id),
                )(
                  div(
                    span(form3.cmnToggle("team-subscribe", "subscribe", checked = info.subscribed)),
                    label(`for` := "team-subscribe")(subscribeToMessages()),
                  ),
                )
              },
              (info.mine && !info.ledByMe) option
                postForm(cls := "quit", action := routes.Team.quit(t.id))(
                  submitButton(cls := "button button-empty button-red confirm")(quitTeam.txt()),
                ),
              t.enabled && info.ledByMe option frag(
                a(
                  href     := routes.Tournament.teamBattleForm(t.id),
                  cls      := "button button-empty text",
                  dataIcon := Icons.trophy,
                )(
                  span(
                    strong(teamBattle()),
                    em(teamBattleOverview()),
                  ),
                ),
                a(
                  href     := s"${routes.Tournament.form}?team=${t.id}",
                  cls      := "button button-empty text",
                  dataIcon := Icons.trophy,
                )(
                  span(
                    strong(teamTournament()),
                    em(teamTournamentOverview()),
                  ),
                ),
                a(
                  href     := routes.Team.pmAll(t.id),
                  cls      := "button button-empty text",
                  dataIcon := Icons.mail,
                )(
                  span(
                    strong(messageAllMembers()),
                    em(messageAllMembersOverview()),
                  ),
                ),
              ),
              ((t.enabled && info.ledByMe) || isGranted(_.ManageTeam)) option
                a(
                  href     := routes.Team.edit(t.id),
                  cls      := "button button-empty text",
                  dataIcon := Icons.gear,
                )(
                  trans.settings.settings(),
                ),
            ),
            t.enabled option div(cls := "team-show__members")(
              st.section(cls := "recent-members")(
                h2(teamRecentMembers()),
                div(cls := "userlist infinitescroll")(
                  pagerNext(members, np => routes.Team.show(t.id, np).url),
                  members.currentPageResults.map { member =>
                    div(cls := "paginated")(showUsernameLight(member))
                  },
                ),
              ),
            ),
          ),
          div(cls := "team-show__content__col2")(
            st.section(cls := "team-show__desc")(
              richText(t.description),
              t.location.map { loc =>
                frag(br, trans.location(), ": ", richText(loc))
              },
            ),
            t.enabled && info.hasRequests option div(cls := "team-show__requests")(
              h2(xJoinRequests.pluralSame(info.requests.size)),
              views.html.team.request.list(info.requests, t.some),
            ),
            div(cls := "team-show__tour-forum")(
              t.enabled && info.tours.nonEmpty option frag(
                st.section(cls := "team-show__tour team-tournaments")(
                  h2(a(href := routes.Team.tournaments(t.id))(trans.tournaments())),
                  table(cls := "slist")(
                    tournaments.renderList(
                      info.tours.next ::: info.tours.past.take(5 - info.tours.next.size),
                    ),
                  ),
                ),
              ),
              t.enabled && ctx.noKid option
                st.section(cls := "team-show__forum")(
                  h2(a(href := teamForumUrl(t.id))(trans.forum())),
                  div(cls := "team-show__forum__posts")(
                    info.forumPosts.take(10).map { post =>
                      a(
                        cls  := "team-show__forum__post",
                        href := routes.ForumPost.redirect(post.postId),
                      )(
                        div(cls := "meta")(
                          strong(post.topicName),
                          em(
                            post.userId map usernameOrId,
                            " - ",
                            momentFromNow(post.createdAt),
                          ),
                        ),
                        p(shorten(post.text, 200)),
                      )
                    },
                  ),
                  a(cls := "more", href := teamForumUrl(t.id))(t.name, " ", trans.forum(), " »"),
                ),
            ),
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
