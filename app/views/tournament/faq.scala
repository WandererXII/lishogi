package views.html
package tournament

import controllers.routes

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._

object faq {

  def page(format: lila.tournament.Format)(implicit ctx: Context) =
    views.html.base.layout(
      title = trans.faq.faqAbbreviation.txt(),
      moreCss = frag(
        cssTag("misc.page"),
        cssTag("tournament.faq"),
      ),
      moreJs = jsTag("tournament.faq"),
    ) {
      main(cls := "page-menu")(
        home.menu("faq"),
        div(cls := "page-menu__content box box-pad")(
          h1(trans.faq.faqAbbreviation()),
          st.group(
            cls        := "radio format-selector",
            role       := "radiogroup",
            aria.label := trans.tourFormat.txt(),
          )(
            lila.tournament.Format.all.map { f =>
              val id = s"format_${f.key}"
              div(
                input(
                  st.id        := id,
                  tpe          := "radio",
                  st.name      := "format",
                  st.value     := f.key,
                  autocomplete := "off",
                  (f.key == format.key) option st.checked,
                ),
                label(`for` := id)(f.trans),
              )
            },
          ),
          div(cls := "body")(
            lila.tournament.Format.all.map(f =>
              div(cls := s"${f.key}${(f.key != format.key) ?? " none"}")(
                apply(f),
              ),
            ),
          ),
        ),
      )
    }

  private case class Item(question: Frag, answer: Frag, open: Boolean = false)

  private val details = tag("details")
  private val summary = tag("summary")

  private def apply(format: lila.tournament.Format)(implicit ctx: Context): Frag =
    items(format).map { i =>
      frag(h3(i.question), i.answer)
    }

  // below the tournament, answers are shown on click
  def ofTour(tour: lila.tournament.Tournament)(implicit ctx: Context): Frag =
    items(
      tour.format,
      tour.mode.rated.some,
      tour.maxPlayersOrDefault.some,
      tour.isPrivate.option(tour.id),
      noBerserk = tour.noBerserk,
      noStreak = tour.noStreak,
    ).map { i =>
      details(i.open option (attr("open") := ""))(
        summary(i.question),
        div(cls := "answer")(i.answer),
      )
    }

  private def items(
      format: lila.tournament.Format,
      rated: Option[Boolean] = none,
      maxPlayers: Option[Int] = none,
      privateId: Option[String] = none,
      noBerserk: Boolean = false,
      noStreak: Boolean = false,
  )(implicit
      ctx: Context,
  ): List[Item] =
    privateId.toList.map { id =>
      Item(
        trans.arena.thisIsPrivate(),
        p(trans.arena.shareUrl(s"$netBaseUrl${routes.Tournament.show(id)}")),
        open = true,
      )
    } ::: (format match {
      case lila.tournament.Format.Arena     => arena(noBerserk, noStreak)
      case lila.tournament.Format.Robin     => robin
      case lila.tournament.Format.Organized => organized
    }) ::: List(
      Item(
        trans.arena.howManyPlayersCanJoin(),
        p(
          maxPlayers match {
            case Some(num) => trans.arena.howManyPlayersCanJoinAnswer(num)
            case None =>
              trans.arena.howManyPlayersCanJoinAnswerDefault(
                lila.tournament.Format.maxPlayers(format),
              )
          },
          br,
          trans.arena.howManyPlayersCanJoinDenied(),
        ),
      ),
      Item(
        trans.arena.isItRated(),
        p(rated match {
          case Some(true)  => trans.arena.isRated()
          case Some(false) => trans.arena.isNotRated()
          case None        => trans.arena.someRated()
        }),
      ),
    )

  private def arena(noBerserk: Boolean, noStreak: Boolean)(implicit ctx: Context) =
    List(
      Item(
        trans.arena.howAreScoresCalculated(),
        if (noStreak)
          frag(
            // the first line has the base scores, the rest is about streaks
            p(~trans.arena.howAreScoresCalculatedAnswer.txt().linesIterator.nextOption()),
            p(trans.arena.noArenaStreaks()),
          )
        else p(trans.arena.howAreScoresCalculatedAnswer()),
      ),
      Item(
        trans.arena.berserk(),
        p(if (noBerserk) trans.arena.noBerserkAllowed() else trans.arena.berserkAnswer()),
      ),
      Item(trans.arena.howIsTheWinnerDecided(), p(trans.arena.howIsTheWinnerDecidedAnswer())),
      Item(trans.arena.howDoesPairingWork(), p(trans.arena.howDoesPairingWorkAnswer())),
      Item(trans.arena.howDoesItEnd(), p(trans.arena.howDoesItEndAnswer())),
      Item(
        trans.arena.otherRules(),
        frag(
          p(trans.arena.thereIsACountdown()),
          p(trans.arena.drawingWithinNbMoves.pluralSame(10)),
          p(trans.arena.drawStreak(30)),
        ),
      ),
    )

  private def arrangementsArticle(implicit ctx: Context) =
    a(href := routes.Article.page("tournament-arrangements"))(
      trans.tourArrangements.howToPlayGames(),
    )

  private def robin(implicit ctx: Context) =
    List(
      Item(
        trans.tourArrangements.howDoesRoundRobinWork(),
        p(trans.tourArrangements.howDoesRoundRobinWorkAnswerNew()),
      ),
      Item(
        trans.tourArrangements.howToPlayGames(),
        frag(p(trans.tourArrangements.howToPlayGamesAnswerNew()), arrangementsArticle),
      ),
      Item(
        trans.tourArrangements.roundRobinScoring(),
        p(trans.tourArrangements.roundRobinScoringAnswer()),
      ),
      Item(
        trans.tourArrangements.roundRobinWinner(),
        p(trans.tourArrangements.roundRobinWinnerAnswer()),
      ),
      Item(trans.arena.howDoesItEnd(), p(trans.arena.howDoesItEndAnswer())),
    )

  private def organized(implicit ctx: Context) =
    List(
      Item(
        trans.tourArrangements.howDoOrganizedTournamentsWork(),
        p(trans.tourArrangements.howDoOrganizedTournamentsWorkAnswerNew()),
      ),
      Item(
        trans.tourArrangements.whoStartsMatches(),
        frag(p(trans.tourArrangements.whoStartsMatchesAnswerNew()), arrangementsArticle),
      ),
      Item(
        trans.tourArrangements.organizedScoring(),
        p(trans.tourArrangements.organizedScoringAnswer()),
      ),
      Item(trans.arena.howIsTheWinnerDecided(), p(trans.arena.howIsTheWinnerDecidedAnswer())),
      Item(trans.arena.howDoesItEnd(), p(trans.arena.howDoesItEndAnswer())),
      Item(
        trans.tourArrangements.howManyGames(),
        p(
          trans.tourArrangements.howManyGamesAnswer.pluralSame(
            lila.tournament.Format.Organized.maxGames,
          ),
        ),
      ),
    )

}
