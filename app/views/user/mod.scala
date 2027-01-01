package views.html.user

import scala.util.matching.Regex

import controllers.routes

import lila.api.Context
import lila.app.templating.Environment._
import lila.app.ui.ScalatagsTemplate._
import lila.common.LilaTime
import lila.common.String.html.richText
import lila.evaluation.Display
import lila.playban.RageSit
import lila.report.Report
import lila.security.Permission
import lila.security.UserSpy
import lila.user.User

object mod {
  private def mzSection(key: String) = div(id := s"mz_$key", cls := "mz-section")

  private val details = tag("details")
  private val summary = tag("summary")

  def sections(all: List[Frag]): Frag = frag(all)

  private def mzTitle(title: Frag, nb: Int = 0) =
    h3(cls := "mz-title")(title, nb > 0 option span(cls := "mz-count")(nb))

  private def actionForm(url: String, hint: String, reload: Boolean = false)(button: Frag) =
    postForm(
      action                   := url,
      title                    := hint,
      cls                      := "xhr",
      attr("data-reload-zone") := reload.option("1"),
    )(button)

  private def markForm(name: String, icon: String, active: Boolean, url: String, hint: String) =
    actionForm(url, hint)(
      submitButton(
        cls                  := List("btn-rack__btn text" -> true, "active" -> active),
        dataIcon             := icon,
        attr("aria-pressed") := active.toString,
      )(name),
    )

  private def rack(content: Frag*) = div(cls := "btn-rack")(content)

  private def actionGroup(name: String)(content: Frag*) =
    div(cls := "mz-group")(
      span(cls := "mz-group__name")(name),
      div(cls := "mz-group__content")(content),
    )

  def actions(u: User, emails: User.Emails, erased: User.Erased)(implicit ctx: Context): Frag =
    mzSection("actions")(
      actionGroup("Marks")(
        rack(
          isGranted(_.MarkEngine) option markForm(
            "Engine",
            Icons.cpu,
            u.marks.engine,
            routes.Mod.engine(u.username, !u.marks.engine).url,
            "This user is clearly cheating. Closes the cheat and print reports.",
          ),
          isGranted(_.MarkBooster) option markForm(
            "Booster",
            Icons.chartLine,
            u.marks.boost,
            routes.Mod.booster(u.username, !u.marks.boost).url,
            "Marks the user as a booster or sandbagger. Closes the boost, playbans and other reports.",
          ),
          isGranted(_.Shadowban) option markForm(
            "Shadowban",
            Icons.talk,
            u.marks.troll,
            routes.Mod.troll(u.username, !u.marks.troll).url,
            "Enable/disable communication features for this user. Closes the comm reports.",
          ),
          isGranted(_.CloseAccount) option markForm(
            "Alt",
            Icons.people,
            u.marks.alt,
            routes.Mod.alt(u.username, !u.marks.alt).url,
            "Preemptively close unauthorized alt. Closes the cheat and print reports.",
          ),
          isGranted(_.RemoveRanking) option markForm(
            "Rankban",
            Icons.trophy,
            u.marks.rankban,
            routes.Mod.rankban(u.username, !u.marks.rankban).url,
            "Include/exclude this user from the rankings.",
          ),
          isGranted(_.ReportBan) option markForm(
            "Reportban",
            Icons.warning,
            u.marks.reportban,
            routes.Mod.reportban(u.username, !u.marks.reportban).url,
            "Enable/disable the report feature for this user.",
          ),
        ),
      ),
      actionGroup("Account")(
        rack(
          if (u.enabled)
            isGranted(_.CloseAccount) option actionForm(
              routes.Mod.closeAccount(u.username).url,
              "Disables this account.",
            )(
              submitButton(cls := "btn-rack__btn text", dataIcon := Icons.forbidden)(
                "Close account",
              ),
            )
          else if (erased.value)
            span(cls := "btn-rack__btn text", dataIcon := Icons.forbidden)("Erased")
          else
            isGranted(_.CloseAccount) option actionForm(
              routes.Mod.reopenAccount(u.username).url,
              "Re-activates this account.",
            )(
              submitButton(cls := "btn-rack__btn active text", dataIcon := Icons.forbidden)(
                "Account closed",
              ),
            ),
          isGranted(_.SetKidMode) option actionForm(
            routes.Mod.kid(u.username).url,
            "Activate kid mode if not already the case",
          )(submitButton(cls := "btn-rack__btn confirm")("Kid")),
          (u.totpSecret.isDefined && isGranted(_.DisableTwoFactor)) option actionForm(
            routes.Mod.disableTwoFactor(u.username).url,
            "Disables two-factor authentication for this account.",
          )(submitButton(cls := "btn-rack__btn confirm")("Disable 2FA")),
          (isGranted(_.Impersonate) || (isGranted(_.Admin) && u.id == "lishogi")) option
            postForm(action := routes.Mod.impersonate(u.username))(
              submitButton(cls := "btn-rack__btn")("Impersonate"),
            ),
        ),
        isGranted(_.SetTitle) option
          postForm(cls := "fide_title", action := routes.Mod.setTitle(u.username))(
            form3.select(
              lila.user.UserForm.title.fill(u.title.map(_.value))("title"),
              lila.user.Title.all.map(t => t.value -> t.value),
              "No title".some,
            ),
          ),
        (isGranted(_.Doxing) && isGranted(_.SetEmail)) option frag(
          postForm(cls := "email", action := routes.Mod.setEmail(u.username))(
            st.input(
              tpe         := "email",
              value       := emails.current.??(_.value),
              name        := "email",
              placeholder := "Email address",
            ),
            submitButton(cls := "button", dataIcon := Icons.correct, title := "Set email"),
          ),
          emails.previous.map { email =>
            span(cls := "mz-dim")(s"Previously $email")
          },
        ),
      ),
      isGranted(_.ModMessage) option actionGroup("Message")(
        actionForm(
          routes.Mod.warn(u.username).url,
          if (isGranted(_.Shadowban)) "Sends a private message. Closes the comm reports."
          else "Sends a private message.",
        )(
          frag(
            st.select(name := "subject", required, attr("aria-label") := "Message to send")(
              st.option(value := "")("Send a warning or message..."),
              lila.msg.MsgPreset.all.map { preset =>
                st.option(value := preset.name, title := preset.enText)(preset.name)
              },
            ),
            submitButton(cls := "button text", dataIcon := Icons.mail)("Send"),
          ),
        ),
      ),
      actionGroup("Tools")(
        rack(
          isGranted(_.MarkEngine) option actionForm(
            routes.Mod.refreshUserAssess(u.username).url,
            "Collect data",
            reload = true,
          )(submitButton(cls := "btn-rack__btn text", dataIcon := Icons.microscope)("Evaluate")),
          isGranted(_.Shadowban) option a(
            cls      := "btn-rack__btn text",
            href     := routes.Mod.communicationPublic(u.id),
            title    := "View communications",
            dataIcon := Icons.talk,
          )("Comms"),
          a(
            cls      := "btn-rack__btn text",
            href     := routes.User.games(u.username, "search"),
            title    := "Search the games of this user",
            dataIcon := Icons.search,
          )("Games"),
          (u.marks.troll && isGranted(_.Shadowban)) option {
            val withForum = isGranted(_.ModerateForum)
            val deleted = List(
              "all PMs",
              "messages in the chatroom, their teams' chats, running official tournaments and featured simuls",
            ) ::: withForum.??(List("all forum posts, with the whole topic if it's the first post"))
            val hint = s"Permanently delete ${deleted.mkString("; ")}."
            actionForm(routes.Mod.deletePmsAndChats(u.username).url, hint)(
              submitButton(
                cls      := "btn-rack__btn text confirm",
                title    := hint,
                dataIcon := Icons.trashBin,
              )(
                if (withForum) "Clear PMs, chats & forum posts" else "Clear PMs & chats",
              ),
            )
          },
        ),
      ),
    )

  def prefs(u: User)(pref: lila.pref.Pref)(implicit ctx: Context) =
    frag(
      canViewRoles(u) option mzSection("roles")(
        (if (isGranted(_.ChangePermission)) a(href := routes.Mod.permissions(u.username))
         else span) (
          strong(cls := "text", dataIcon := " ")("Permissions: "),
          if (u.roles.isEmpty) "Add some" else Permission(u.roles).map(_.name).mkString(", "),
        ),
      ),
      (pref.keyboardMove != lila.pref.Pref.KeyboardMove.NO) option mzSection("preferences")(
        strong(cls := "text", dataIcon := Icons.gear)("Notable preferences: "),
        "keyboard moves",
      ),
    )

  def showRageSit(rageSit: RageSit) =
    mzSection("sitdccounter")(
      strong(cls := "text")("Ragesit counter: "),
      span(rageSit.counterView),
    )

  def plan(charges: List[lila.plan.Charge])(implicit ctx: Context): Option[Frag] =
    charges.headOption.map { firstCharge =>
      mzSection("plan")(
        strong(cls := "text", dataIcon := Icons.patron)(
          "Patron payments",
          isGranted(_.PayPal) option {
            firstCharge.payPal.flatMap(_.subId).map { subId =>
              frag(
                " - ",
                a(
                  href := s"https://www.paypal.com/fr/cgi-bin/webscr?cmd=_profile-recurring-payments&encrypted_profile_id=$subId",
                )("[PayPal sub]"),
              )
            }
          },
        ),
        ul(
          charges.map { c =>
            li(
              c.cents.usd.toString,
              " with ",
              c.serviceName,
              " on ",
              showDateTimeUTC(c.date),
              " UTC",
            )
          },
        ),
        br,
      )
    }

  def modLog(history: List[lila.mod.Modlog], appeal: Option[lila.appeal.Appeal])(implicit
      ctx: Context,
  ) =
    mzSection("mod_log")(
      mzTitle("Mod log", history.size),
      appeal map { a =>
        div(cls := "mz-appeal")(
          strong(
            if (isGranted(_.Appeals))
              st.a(href := routes.Appeal.show(a.id))("Appeal: ", a.status.toString)
            else frag("Appeal: ", a.status.toString),
          ),
          a.msgs.lastOption.map(m => p(shorten(m.text, 140))),
          a.msgs.sizeIs > 1 option p(cls := "mz-dim")(
            "and ",
            pluralize("earlier message", a.msgs.size - 1),
          ),
        )
      },
      if (history.isEmpty) p(cls := "mz-dim")("Nothing to show")
      else
        ul(cls := "mz-list")(
          history.map { e =>
            li(
              showUsernameById(e.mod.some, withOnline = false),
              " ",
              strong(e.showAction),
              " ",
              e.details,
              " ",
              momentFromNowServer(e.date),
            )
          },
        ),
    )

  def notes(u: User, notes: List[lila.user.Note])(implicit ctx: Context): Frag =
    mzSection("notes")(
      mzTitle("Mod notes", notes.size),
      isGranted(_.ModNote) option postForm(
        cls    := "xhr mz-note-form",
        action := routes.Mod.note(u.username),
      )(
        textarea(
          name        := "text",
          placeholder := "Write a mod note",
          required,
          minlength := 3,
          maxlength := 2000,
        ),
        div(
          isGranted(_.Doxing) option label(
            input(tpe := "checkbox", name := "dox", value := "true"),
            " Doxing info",
          ),
          submitButton(cls := "button text", dataIcon := Icons.pencil)("Add note"),
        ),
      ),
      notes.nonEmpty option ul(cls := "mz-list")(
        notes.map { note =>
          li(
            showUsernameById(note.from.some, withOnline = false),
            " ",
            note.dox option "dox ",
            momentFromNowServer(note.date),
            div(cls := "mz-text")(richText(note.text)),
          )
        },
      ),
    )

  // simul game study tournament
  private val commFlagRegex = """\[FLAG\] (\w+)/(\w{8})(?:/w)? (.+)(?:\n|$)""".r

  private def canSee(r: Report)(implicit ctx: Context) =
    isGranted(_.SeeReport) && (!r.isComm || isGranted(_.Shadowban))

  private def atomText(r: Report, atom: Report.Atom)(implicit ctx: Context): Frag =
    if (canSee(r)) fullAtomText(atom)
    else shorten(atom.text, 200)

  private def fullAtomText(atom: Report.Atom) =
    richText(
      commFlagRegex.replaceAllIn(
        atom.simplifiedText,
        m => {
          val id = m.group(2)
          val path = m.group(1) match {
            case "game"       => routes.Round.gameOrChallengeDefault(id)
            case "tournament" => routes.Tournament.show(id)
            case _            => s"/${m.group(1)}/$id"
          }
          Regex.quoteReplacement(s"$netBaseUrl$path ${m.group(3)}\n")
        },
      ),
    )

  private def gamesBetween(u: User, opponent: User.ID) =
    s"${routes.User.games(u.username, "search")}?players.b=$opponent"

  private def reportAtom(u: User, r: Report, atom: Report.Atom)(implicit ctx: Context) =
    li(cls := "mz-atom")(
      div(cls := "mz-atom__head")(
        reportScore(atom.score),
        showUsernameById(atom.by.value.some, withOnline = false, withModLink = true),
        momentFromNowServer(atom.at),
        atom.byHuman option a(cls := "mz-atom__games", href := gamesBetween(u, atom.by.value))(
          "View games",
        ),
      ),
      div(cls := "atom-text mz-text")(atomText(r, atom)),
    )

  private def reportCard(u: User, r: Report)(implicit ctx: Context) = {
    val shown = 3
    val atoms = r.bestAtoms(r.atoms.size)
    div(cls := List("mz-report" -> true, "closed" -> r.closed))(
      div(cls := "mz-report__head")(
        reportScore(r.score),
        strong(r.reason.name),
        r.room == lila.report.Room.Xfiles option span(cls := "mz-tag")(r.room.name),
        span(cls := "mz-dim")(
          pluralize("reporter", atoms.size),
          r.closed option r.processedBy.map { by =>
            frag(", closed by ", showUsernameById(by.some, withOnline = false))
          },
        ),
        div(cls := "mz-report__actions")(
          r.boostWith map { userId =>
            a(cls := "button button-thin button-empty", href := gamesBetween(u, userId))(
              "View games",
            )
          },
          canSee(r) option {
            if (r.open)
              frag(
                r.room != lila.report.Room.Xfiles option actionForm(
                  routes.Report.xfiles(r.id).url,
                  "Move to the X-Files, out of the main queue",
                )(submitButton(cls := "button button-thin button-empty")("X-Files")),
                actionForm(routes.Report.process(r.id).url, "Close this report as processed")(
                  submitButton(cls := "button button-thin")("Close"),
                ),
              )
            else
              actionForm(routes.Report.reopen(r.id).url, "Put this report back in the queue")(
                submitButton(cls := "button button-thin button-empty")("Reopen"),
              )
          },
        ),
      ),
      ul(cls := "mz-atoms")(atoms.take(shown).map(reportAtom(u, r, _))),
      (canSee(r) && atoms.sizeIs > shown) option details(id := s"mz_report_${r.id}")(
        summary(s"${atoms.size - shown} more"),
        ul(cls := "mz-atoms")(atoms.drop(shown).map(reportAtom(u, r, _))),
      ),
    )
  }

  def reports(u: User, reports: Report.ByAndAbout)(implicit ctx: Context): Frag = {
    val (open, closed) = reports.about.partition(_.open)
    val closable       = open.filter(canSee(_))
    mzSection("reports")(
      div(cls := "mz-head")(
        mzTitle("Open reports", open.size),
        isGranted(_.SeeReport) option div(cls := "mz-report__actions")(
          closable.sizeIs > 1 option actionForm(
            routes.Report.processMany(u.username).url,
            "Close all these reports as processed",
          )(
            frag(
              form3.hidden("ids", closable.map(_.id).mkString(",")),
              submitButton(cls := "button button-thin")(s"Close all ${closable.size}"),
            ),
          ),
          a(
            cls   := "button button-thin button-empty",
            href  := routes.Report.next(u.id.some),
            title := "Go to the next reported user",
          )("Next reported user"),
        ),
      ),
      if (open.isEmpty) p(cls := "mz-dim")("No open reports")
      else open.map(reportCard(u, _)),
      closed.nonEmpty option details(id := "mz_reports_closed", cls := "mz-details")(
        summary("Closed reports ", span(cls := "mz-count")(closed.size)),
        closed.map(reportCard(u, _)),
      ),
      reports.by.nonEmpty option details(id := "mz_reports_sent", cls := "mz-details")(
        summary(s"Reports sent by ${u.username} ", span(cls := "mz-count")(reports.by.size)),
        ul(cls := "mz-atoms")(
          for {
            r    <- reports.by
            atom <- r.atomBy(lila.report.ReporterId(u.id))
          } yield li(cls := "mz-atom")(
            div(cls := "mz-atom__head")(
              reportScore(atom.score),
              strong(r.reason.name),
              showUsernameById(r.user.some, withOnline = false, withModLink = true),
              momentFromNowServer(atom.at),
              span(cls := "mz-dim")(if (r.open) "open" else "closed"),
            ),
            div(cls := "atom-text mz-text")(atomText(r, atom)),
          ),
        ),
      ),
    )
  }

  def assessments(pag: lila.evaluation.PlayerAggregateAssessment.WithGames)(implicit
      ctx: Context,
  ): Frag = {
    val shown = pag.pag.playerAssessments.sortBy(-_.assessment.id).take(15)
    mzSection("assessments")(
      mzTitle("Evaluation"),
      pag.pag.sfAvgBlurs.map { blursYes =>
        p(cls := "text", dataIcon := Icons.error)(
          "ACPL in games with blurs is ",
          strong(blursYes._1),
          " [",
          blursYes._2,
          " , ",
          blursYes._3,
          "]",
          pag.pag.sfAvgNoBlurs ?? { blursNo =>
            frag(
              " against ",
              strong(blursNo._1),
              " [",
              blursNo._2,
              ", ",
              blursNo._3,
              "] in games without blurs.",
            )
          },
        )
      },
      pag.pag.sfAvgLowVar.map { lowVar =>
        p(cls := "text", dataIcon := Icons.error)(
          "ACPL in games with consistent move times is ",
          strong(lowVar._1),
          " [",
          lowVar._2,
          ", ",
          lowVar._3,
          "]",
          pag.pag.sfAvgHighVar ?? { highVar =>
            frag(
              " against ",
              strong(highVar._1),
              " [",
              highVar._2,
              ", ",
              highVar._3,
              "] in games with random move times.",
            )
          },
        )
      },
      div(cls := "mz-table")(
        table(cls := "slist")(
          thead(
            tr(
              th("Opponent"),
              th("Game"),
              th("#Moves"),
              th("Centi-Pawn", br, "(Avg ± SD)"),
              th("Move Times", br, "(Avg ± SD)"),
              th(span(title := "The frequency of which the user leaves the game page.")("Blurs")),
              th("Date"),
              th(span(title := "Aggregate match")(raw("&Sigma;"))),
            ),
          ),
          tbody(
            shown.map { result =>
              tr(
                td(
                  a(href := routes.Round.gameOrChallenge(result.gameId, result.color.name))(
                    pag.pov(result) match {
                      case None    => result.gameId
                      case Some(p) => showPlayer(p.opponent, withOnline = false, withLink = false)
                    },
                  ),
                ),
                td(
                  pag.pov(result).map { p =>
                    a(href := routes.Round.gameOrChallenge(p.gameId, p.color.name))(
                      p.game.isTournament option iconTag(Icons.trophy),
                      iconTag(p.game.perfType.icon),
                      shortClockName(p.game.clock.map(_.config)),
                    )
                  },
                ),
                td(span(pag.pov(result).fold("?")(p => p.game.playedPlies.toString))),
                td(
                  span(
                    cls      := s"sig sig_${Display.stockfishSig(result)}",
                    dataIcon := Icons.circleFull,
                  ),
                  s" ${result.sfAvg} ± ${result.sfSd}",
                ),
                td(
                  span(
                    cls      := s"sig sig_${Display.moveTimeSig(result)}",
                    dataIcon := Icons.circleFull,
                  ),
                  s" ${result.mtAvg / 10} ± ${result.mtSd / 10}",
                  (~result.mtStreak) ?? frag(br, "STREAK"),
                ),
                td(
                  span(cls := s"sig sig_${Display.blurSig(result)}", dataIcon := Icons.circleFull),
                  s" ${result.blurs}%",
                  result.blurStreak.filter(8.<=) map { s =>
                    frag(br, s"STREAK $s/12")
                  },
                ),
                td(
                  span(
                    pag
                      .pov(result)
                      .fold("?") { p =>
                        val (year, month, day) = LilaTime.yearMonthDay(p.game.movedAt)
                        s"$day.$month.$year"
                      },
                  ),
                ),
                td(
                  div(cls := "aggregate")(
                    span(cls := s"sig sig_${result.assessment.id}")(result.assessment.emoticon),
                  ),
                ),
              )
            },
          ),
        ),
      ),
    )
  }

  private val sortNumberTh    = th(attr("data-sort-method") := "number")
  private val dataSort        = attr("data-sort")
  private val dataTags        = attr("data-tags")
  private val playban         = iconTag(Icons.clock)
  private val alt: Frag       = i("A")
  private val shadowban: Frag = iconTag(Icons.talk)
  private val boosting: Frag  = iconTag(Icons.chartLine)
  private val engine: Frag    = iconTag(Icons.cpu)
  private val closed: Frag    = iconTag(Icons.forbidden)
  private val clean: Frag     = iconTag(Icons.person)
  private val reportban       = iconTag(Icons.warning)
  private val notesText       = iconTag(Icons.pencil)
  private def markTd(nb: Int, content: => Frag) =
    if (nb > 0) td(cls := "i", dataSort := nb)(content)
    else td

  def otherUsers(
      u: User,
      spy: UserSpy,
      othersWithEmail: UserSpy.WithMeSortedWithEmails,
      notes: List[lila.user.Note],
      bans: Map[String, Int],
      max: Int,
      showIpPrint: Boolean,
  )(implicit ctx: Context): Frag =
    mzSection("others")(
      mzTitle("Linked users", spy.otherUsers.size),
      div(cls := "mz-table")(
        table(cls := "slist")(
          thead(
            tr(
              th("User"),
              th("Email"),
              sortNumberTh("Same"),
              th("Games"),
              sortNumberTh(playban)(cls   := "i", title := "Playban"),
              sortNumberTh(alt)(cls       := "i", title := "Alt"),
              sortNumberTh(shadowban)(cls := "i", title := "Shadowban"),
              sortNumberTh(boosting)(cls  := "i", title := "Boosting"),
              sortNumberTh(engine)(cls    := "i", title := "Engine"),
              sortNumberTh(closed)(cls    := "i", title := "Closed"),
              sortNumberTh(reportban)(cls := "i", title := "Reportban"),
              sortNumberTh(notesText)(cls := "i", title := "Notes"),
              sortNumberTh("Created"),
              sortNumberTh("Active"),
              isGranted(_.CloseAccount) option th,
            ),
          ),
          tbody(
            othersWithEmail.others.map { case other @ UserSpy.OtherUser(o, _, _) =>
              val dox        = isGranted(_.Doxing) || (o.lameOrAlt && !o.hasTitle)
              val identified = dox || o == u
              val userNotes =
                notes.filter(n => n.to == o.id && (ctx.me.exists(n.isFrom) || isGranted(_.Doxing)))
              tr(
                // only used to filter by the rows of the identification section
                showIpPrint option {
                  dataTags := s"${other.ips.mkString(" ")} ${other.fps.mkString(" ")}"
                },
                cls := (o == u) option "same",
              )(
                if (identified)
                  td(dataSort := o.id)(
                    frag(showUsername(o, withModLink = true), s" (${o.perfs.bestRating})"),
                  )
                else td,
                if (dox) td(othersWithEmail emailValueOf o)
                else td,
                td(
                  // show prints and ips separately
                  dataSort := other.score + (other.ips.nonEmpty ?? 1000000) + (other.fps.nonEmpty ?? 3000000),
                )(
                  List(other.ips.size -> "IP", other.fps.size -> "Print")
                    .collect {
                      case (nb, kind) if nb > 0 => s"$nb $kind"
                    }
                    .mkString(", "),
                ),
                td(dataSort := o.count.game)(o.count.game.localize),
                markTd(~bans.get(o.id), playban(cls := "text")(~bans.get(o.id))),
                markTd(o.marks.alt ?? 1, alt),
                markTd(o.marks.troll ?? 1, shadowban),
                markTd(o.marks.boost ?? 1, boosting),
                markTd(o.marks.engine ?? 1, engine),
                markTd(o.disabled ?? 1, closed),
                markTd(o.marks.reportban ?? 1, reportban),
                userNotes.nonEmpty option {
                  val content = frag(
                    notesText(
                      title := s"Notes from ${userNotes.map(_.from).map(usernameOrId).mkString(", ")}",
                      cls := "is-green",
                    ),
                    userNotes.size,
                  )
                  td(dataSort := userNotes.size)(
                    if (identified) a(href := s"${routes.User.show(o.username)}?notes")(content)
                    else content,
                  )
                } getOrElse td(dataSort := 0),
                td(dataSort := o.createdAt.toEpochMilli)(momentFromNowServer(o.createdAt)),
                td(dataSort := o.seenAt.map(_.toEpochMilli.toString))(
                  o.seenAt.map(momentFromNowServer),
                ),
                isGranted(_.CloseAccount) option td(
                  (identified && o.enabled) option button(
                    cls  := "button button-empty button-thin button-red mark-alt",
                    href := routes.Mod.alt(o.id, !o.marks.alt),
                  )("ALT"),
                ),
              )
            },
          ),
        ),
      ),
      (max < 1000 && othersWithEmail.others.sizeIs >= max) option button(
        cls := "button more-others",
      )(
        "Load more users",
      ),
    )

  def identification(spy: UserSpy)(implicit ctx: Context): Frag = {
    val canIpBan = isGranted(_.IpBan)
    val canFpBan = isGranted(_.PrintBan)
    mzSection("identification")(
      mzTitle("Identification"),
      div(cls := "mz-table spy_uas")(
        table(cls := "slist slist--sort")(
          thead(
            tr(
              th(pluralize("Device", spy.uas.size)),
              th("OS"),
              th("Client"),
              sortNumberTh("Date"),
              th("Flag"),
            ),
          ),
          tbody(
            spy.uas
              .sortBy(-_.seconds)
              .map { ua =>
                import ua.value.client._
                tr(
                  td(if (device.family == "Other") "Computer" else device.family),
                  td(parts(os.family.some, os.major)),
                  td(parts(userAgent.family.some, userAgent.major)),
                  td(dataSort := ua.date.toEpochMilli)(momentFromNowServer(ua.date)),
                  td(
                    if (ua.value.app) "APP"
                    else if (ua.value.mobile) "MOB"
                    else "",
                  ),
                )
              },
          ),
        ),
      ),
      div(cls := "mz-table spy_ips")(
        table(cls := "slist spy_filter slist--sort")(
          thead(
            tr(
              th(pluralize("IP", spy.ips.size)),
              sortNumberTh("Alts"),
              sortNumberTh("Date"),
              canIpBan option sortNumberTh,
            ),
          ),
          tbody(
            spy.ips.sortBy(-_.alts.score).map { ip =>
              tr(cls := ip.blocked option "blocked")(
                td(
                  if (canIpBan) a(href := routes.Mod.singleIp(ip.ip.value.value))(ip.ip.value)
                  else frag(ip.ip.value),
                ),
                td(dataSort := ip.alts.score)(altMarks(ip.alts)),
                td(dataSort := ip.ip.date.toEpochMilli)(momentFromNowServer(ip.ip.date)),
                canIpBan option td(dataSort := (9999 - ip.alts.cleans))(
                  button(
                    cls := List(
                      "button button-empty" -> true,
                      "button-discouraging" -> (ip.alts.cleans > 0),
                    ),
                    href := routes.Mod.singleIpBan(!ip.blocked, ip.ip.value.value),
                  )("BAN"),
                ),
              )
            },
          ),
        ),
      ),
      div(cls := "mz-table spy_fps")(
        table(cls := "slist spy_filter slist--sort")(
          thead(
            tr(
              th(pluralize("Print", spy.prints.size)),
              sortNumberTh("Alts"),
              sortNumberTh("Date"),
              canFpBan option sortNumberTh,
            ),
          ),
          tbody(
            spy.prints.sortBy(-_.alts.score).map { fp =>
              tr(cls := fp.banned option "blocked")(
                td(
                  if (canFpBan) a(href := routes.Mod.print(fp.fp.value.value))(fp.fp.value)
                  else frag(fp.fp.value),
                ),
                td(dataSort := fp.alts.score)(altMarks(fp.alts)),
                td(dataSort := fp.fp.date.toEpochMilli)(momentFromNowServer(fp.fp.date)),
                canFpBan option td(dataSort := (9999 - fp.alts.cleans))(
                  button(
                    cls := List(
                      "button button-empty" -> true,
                      "button-discouraging" -> (fp.alts.cleans > 0),
                    ),
                    href := routes.Mod.printBan(!fp.banned, fp.fp.value.value),
                  )("BAN"),
                ),
              )
            },
          ),
        ),
      ),
    )
  }

  private def parts(ps: Option[String]*) = ps.flatten.distinct mkString " "

  private def altMarks(alts: UserSpy.Alts) =
    List[(Int, Frag)](
      alts.boosters -> boosting,
      alts.engines  -> engine,
      alts.trolls   -> shadowban,
      alts.alts     -> alt,
      alts.closed   -> closed,
      alts.cleans   -> clean,
    ) collect {
      case (nb, tag) if nb > 4 => frag(List.fill(3)(tag), "+", nb - 3)
      case (nb, tag) if nb > 0 => frag(List.fill(nb)(tag))
    }

  def userMarks(o: User) =
    div(cls := "user_marks")(
      o.marks.troll option shadowban,
      o.marks.boost option boosting,
      o.marks.engine option engine,
      o.disabled option closed,
      o.marks.reportban option reportban,
    )
}
