package views.html.user

import controllers.routes
import play.api.i18n.Lang
import play.api.mvc.Call

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.user.User

object bits {

  def communityMenu(active: String)(implicit ctx: Context) =
    st.nav(cls := "page-menu__menu subnav")(
      a(cls := active.active("leaderboard"), href := routes.User.list)(trans.leaderboard()),
      a(
        cls  := active.active("ratings"),
        href := routes.Stat.ratingDistribution(lila.rating.PerfType.RealTime.key),
      )(
        trans.ratingStats(),
      ),
      a(cls := active.active("tournament"), href := routes.Tournament.leaderboard)(
        trans.tournamentWinners(),
      ),
      a(cls := active.active("shield"), href := routes.Tournament.shields)(
        trans.tournamentShields(),
      ),
      a(cls := active.active("bots"), href := routes.PlayApi.botOnline)(trans.onlineBots()),
    )

  def leaderboard(header: Frag, url: Option[Call] = none, modifier: String = "")(rows: Seq[Frag]) =
    st.section(cls := s"leaderboard slist-light $modifier")(
      url.fold(div(cls := "slist-light__top")(header)) { u =>
        a(cls := "slist-light__top", href := u)(header)
      },
      div(cls := "slist-light__content")(
        if (rows.isEmpty) div(cls := "slist-light__empty")("-")
        else rows,
      ),
    )

  def miniClosed(u: User)(implicit ctx: Context) =
    frag(
      div(cls := "title")(showUsername(u, withTooltip = false)),
      div(style := "padding: 20px 8px; text-align: center")(trans.settings.thisAccountIsClosed()),
    )

  private val signalTag = tag("signal")

  def signalBars(v: Int)(implicit lang: Lang) = {
    val label = v match {
      case 1 => trans.poorConnection
      case 2 => trans.decentConnection
      case 3 => trans.goodConnection
      case _ => trans.excellentConnection
    }
    signalTag(title := label.txt(), cls := s"q$v")(
      (1 to 4).map { b =>
        i((v < b) option (cls := "off"))
      },
    )
  }

  def perfTrophies(u: User, rankMap: lila.rating.UserRankMap)(implicit lang: Lang) =
    !u.lame ??
      rankMap.toList.sortBy(_._2).collect {
        case (perf, rank) if rank == 1 =>
          span(cls := "trophy perf top1", title := trans.xChampion.txt(perf.trans))(
            img(src := staticUrl("images/trophy/Big-Gold-Cup.png")),
          )
        case (perf, rank) if rank <= 2 =>
          span(cls := "trophy perf top2", title := trans.xTopTwo.txt(perf.trans))(
            img(src := staticUrl("images/trophy/Big-Silver-Cup.png")),
          )
        case (perf, rank) if rank <= 3 =>
          span(cls := "trophy perf top3", title := trans.xTopThree.txt(perf.trans))(
            img(src := staticUrl("images/trophy/Fancy-Gold.png")),
          )
        case (perf, rank) if rank <= 10 =>
          span(cls := "trophy perf top10", title := trans.xTopTen.txt(perf.trans))(
            img(src := staticUrl("images/trophy/Gold-Cup.png")),
          )
      }

  def claimTitle(implicit ctx: Context) =
    div(cls := "claim-title")(
      h2(dataIcon := Icons.toriGate, cls := "text")(
        trans.congratulationsRatingThreshold(2500),
      ),
      p(trans.titleVerificationReason()),
      p(trans.titleVerificationContact(contactEmailLink)),
      postForm(action := routes.Pref.verifyTitle)(
        button(cls := "button text", dataIcon := Icons.correct, name := "v", value := true)(
          trans.gotItThanks(),
        ),
        button(cls := "button", name := "v", value := false)(trans.noOfficialTitle()),
      ),
    )

  def ratingHistoryContainer = div(cls := "rating-history-container")(
    div(cls := "time-selector-buttons btn-rack"),
    spinner,
    div(cls := "chart-container")(canvas(cls := "rating-history")),
  )
}
