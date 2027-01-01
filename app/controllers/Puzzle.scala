package controllers

import java.time.Instant
import scala.concurrent.duration._
import scala.util.chaining._

import play.api.data.Form
import play.api.libs.json._
import views._

import lila.api.BodyContext
import lila.api.Context
import lila.app._
import lila.common.HTTPRequest
import lila.common.config.MaxPerSecond
import lila.puzzle.PuzzleDashboard
import lila.puzzle.PuzzleDifficulty
import lila.puzzle.PuzzleForm.RoundData
import lila.puzzle.PuzzleReplay
import lila.puzzle.PuzzleTheme
import lila.puzzle.{ Puzzle => Puz }

final class Puzzle(
    env: Env,
    apiC: => Api,
) extends LilaController(env) {

  private def renderJson(
      puzzleOpt: Option[Puz],
      theme: PuzzleTheme,
      replay: Option[PuzzleReplay] = None,
      newUser: Option[lila.user.User] = None,
  )(implicit
      ctx: Context,
  ): Fu[JsObject] =
    puzzleOpt.fold(fuccess(Json.obj("noPuzzle" -> true))) { puzzle =>
      val user = newUser orElse ctx.me
      env.puzzle.jsonView(
        puzzle = puzzle,
        theme = theme,
        replay = replay,
        user = user,
      ) map {
        _.add("casual" -> user.exists(env.puzzle.api.casual(_, puzzle.id)))
      }
    }

  // a directly linked puzzle the user has never played is casual: unrated, round not stored
  private def setCasualIfUnplayed(puzzle: Puz)(implicit ctx: Context): Funit =
    ctx.me ?? { me =>
      !env.puzzle.api.round.exists(me, puzzle.id) map {
        _ ?? env.puzzle.api.casual.set(me, puzzle.id)
      }
    }

  private def NoBotJson(a: => Fu[play.api.mvc.Result])(implicit
      ctx: Context,
  ): Fu[play.api.mvc.Result] =
    if (ctx.me.exists(_.isBot)) fuccess(notForBotAccounts) else a

  private def renderShow(
      puzzle: Puz,
      theme: PuzzleTheme,
      themeView: Boolean = true, // not tied to a single puzzle
      replay: Option[PuzzleReplay] = None,
  )(implicit
      ctx: Context,
  ) =
    renderJson(puzzle.some, theme, replay) zip
      ctx.me.??(u => env.puzzle.session.getDifficulty(u) dmap some) map { case (json, difficulty) =>
        Ok(
          views.html.puzzle
            .show(puzzle, theme, json, env.puzzle.jsonView.pref(ctx.pref), themeView, difficulty),
        ).enableSharedArrayBuffer
      }

  def daily =
    Open { implicit ctx =>
      NoBot {
        OptionFuResult(env.puzzle.daily.get) { daily =>
          negotiate(
            html = renderShow(daily.puzzle, PuzzleTheme.mix),
            json = renderJson(daily.puzzle.some, PuzzleTheme.mix) dmap { Ok(_) },
          ) dmap (_.noCache)
        }
      }
    }

  def apiDaily =
    Action.async { implicit req =>
      env.puzzle.daily.get flatMap {
        _.fold(NotFound.fuccess) { daily =>
          JsonOk(env.puzzle.jsonView(daily.puzzle, PuzzleTheme.mix, none, none)(reqLang))
        }
      }
    }

  def home =
    Open { implicit ctx =>
      NoBot {
        val theme = PuzzleTheme.mix
        nextPuzzleForMe(theme.key) flatMap {
          _.fold(fuccess(redirectNoPuzzle)) {
            renderShow(_, theme)
          }
        }
      }
    }

  private def redirectNoPuzzle(implicit ctx: Context) =
    Redirect(routes.Puzzle.themes).flashFailure(lila.i18n.I18nKeys.puzzle.noMorePuzzles.txt())

  private def nextPuzzleForMe(theme: PuzzleTheme.Key)(implicit ctx: Context): Fu[Option[Puz]] =
    (ctx.me match {
      case Some(me) => env.puzzle.session.nextPuzzleFor(me, theme)
      case None     => env.puzzle.anon.getOneFor(theme) orFail "Couldn't find a puzzle for anon!"
    }).map(some).recover { case _ => none }

  def complete(themeStr: String, id: String) =
    OpenBody { implicit ctx =>
      NoBot {
        Puz.toId(id) ?? { pid =>
          onComplete(env.puzzle.forms.round)(pid, PuzzleTheme findOrAny themeStr)
        }
      }
    }

  def ofPlayer(name: Option[String], page: Int) =
    Open { implicit ctx =>
      val fixed = name.map(_.trim).filter(_.nonEmpty)
      fixed.fold(fuccess(ctx.me))(env.user.repo.enabledNamed) flatMap { userOpt =>
        userOpt.?? { env.puzzle.api.puzzle.of(_, page) dmap some } map { puzzles =>
          Ok(views.html.puzzle.ofPlayer(~fixed, userOpt, puzzles))
        }
      }
    }

  private def onComplete[A](form: Form[RoundData])(id: Puz.Id, theme: PuzzleTheme)(implicit
      ctx: BodyContext[A],
  ) = {
    implicit val req = ctx.body
    lila.mon.puzzle.round.attempt(ctx.isAuth, theme.key.value).increment()
    form
      .bindFromRequest()
      .fold(
        jsonFormError,
        data =>
          {
            ctx.me match {
              case Some(me) =>
                env.puzzle.finisher(id, theme.key, me, data.result, data.noRating) flatMap {
                  _ ?? { case (round, perf) =>
                    val newUser = me.copy(perfs = me.perfs.copy(puzzle = perf))
                    for {
                      _ <- env.puzzle.session.onComplete(round, theme.key)
                      json <- data.replayDays match {
                        case None =>
                          for {
                            next     <- nextPuzzleForMe(theme.key)
                            nextJson <- renderJson(next, theme, none, newUser.some)
                          } yield Json.obj(
                            "round" -> env.puzzle.jsonView.roundJson(me, round, perf),
                            "next"  -> nextJson,
                          )
                        case Some(replayDays) =>
                          for {
                            _    <- env.puzzle.replay.onComplete(round, replayDays, theme.key)
                            next <- env.puzzle.replay(me, replayDays.some, theme.key)
                            json <- next match {
                              case None =>
                                fuccess(
                                  Json.obj(
                                    "round" -> env.puzzle.jsonView.roundJson(me, round, perf),
                                    "replayComplete" -> true,
                                  ),
                                )
                              case Some((puzzle, replay)) =>
                                renderJson(puzzle.some, theme, replay.some) map { nextJson =>
                                  Json.obj(
                                    "round" -> env.puzzle.jsonView.roundJson(me, round, perf),
                                    "next"  -> nextJson,
                                  )
                                }
                            }
                          } yield json
                      }
                    } yield json
                  }
                }
              case None =>
                env.puzzle.finisher.incPuzzlePlays(id)
                nextPuzzleForMe(theme.key) flatMap {
                  renderJson(_, theme)
                } map { json =>
                  Json.obj("next" -> json)
                }
            }
          } dmap { json => Ok(json) as JSON },
      )
  }

  def vote(id: String) =
    AuthBody { implicit ctx => me =>
      NoBot {
        implicit val req = ctx.body
        env.puzzle.forms.vote
          .bindFromRequest()
          .fold(
            jsonFormError,
            vote =>
              env.puzzle.api.vote.update(Puz.Id(id), me, vote) map {
                if (_) jsonOkResult else notFoundJsonSync("No round to vote on")
              },
          )
      }
    }

  def delete(id: String) =
    Secure(_.Puzzles) { _ => me =>
      env.puzzle.api.puzzle.downvoteToDeletion(Puz.Id(id)) >>
        env.mod.logApi.puzzleDelete(lila.report.Mod(me), id) inject jsonOkResult
    }

  def voteTheme(id: String, themeStr: String) =
    AuthBody { implicit ctx => me =>
      NoBot {
        PuzzleTheme.findDynamic(themeStr) ?? { theme =>
          implicit val req = ctx.body
          env.puzzle.forms.themeVote
            .bindFromRequest()
            .fold(
              jsonFormError,
              vote =>
                env.puzzle.api.theme.vote(me, Puz.Id(id), theme.key, vote) map {
                  if (_) jsonOkResult else notFoundJsonSync("No round to vote on")
                },
            )
        }
      }
    }

  def setDifficulty(theme: String) =
    AuthBody { implicit ctx => me =>
      NoBot {
        implicit val req = ctx.body
        env.puzzle.forms.difficulty
          .bindFromRequest()
          .fold(
            jsonFormError,
            diff =>
              PuzzleDifficulty.find(diff) ?? { env.puzzle.session.setDifficulty(me, _) } inject
                Redirect(routes.Puzzle.show(theme)),
          )
      }
    }

  def themes = Open { implicit ctx =>
    env.puzzle.api.theme.categorizedWithCount map { themes =>
      if (HTTPRequest acceptsApiJson ctx.req) JsonOk(env.puzzle.jsonView.themes(themes))
      else Ok(views.html.puzzle.theme.list(themes))
    } dmap (_.withHeaders("Vary" -> "Accept"))
  }

  def show(themeOrId: String) = Open { implicit ctx =>
    NoBot {
      PuzzleTheme.find(themeOrId) match {
        case Some(theme) =>
          nextPuzzleForMe(theme.key) flatMap {
            _.fold(fuccess(redirectNoPuzzle)) {
              renderShow(_, theme)
            }
          }
        case None if themeOrId.sizeIs == Puz.idSize =>
          OptionFuResult(env.puzzle.api.puzzle find Puz.Id(themeOrId)) { puz =>
            setCasualIfUnplayed(puz) >>
              renderShow(puz, PuzzleTheme.mix, themeView = false)
          }
        case None => fuccess(Redirect(routes.Puzzle.home))
      }
    }
  }

  def showWithTheme(themeKey: String, id: String) = Open { implicit ctx =>
    NoBot {
      val theme = PuzzleTheme.findOrAny(themeKey)
      OptionFuResult(env.puzzle.api.puzzle find Puz.Id(id)) { puzzle =>
        if (theme == PuzzleTheme.mix || puzzle.themes.contains(theme.key))
          setCasualIfUnplayed(puzzle) >> renderShow(puzzle, theme, themeView = false)
        else Redirect(routes.Puzzle.show(puzzle.id.value)).fuccess
      }
    }
  }

  def frame =
    Action.async { implicit req =>
      env.puzzle.daily.get map {
        case None        => NotFound
        case Some(daily) => html.puzzle.embed(daily)
      }
    }

  def activity =
    Scoped(_.Puzzle.Read) { req => me =>
      val config = lila.puzzle.PuzzleActivity.Config(
        user = me,
        max = getInt("max", req) map (_ atLeast 1),
        before = getLong("before", req) map { Instant.ofEpochMilli(_) },
        perSecond = MaxPerSecond(20),
      )
      apiC
        .GlobalConcurrencyLimitPerIpAndUserOption(req, me.some)(
          env.puzzle.activity.stream(config),
        ) { source =>
          Ok.chunked(source).as(ndJsonContentType) pipe noProxyBuffer
        }
        .fuccess
    }

  def apiDashboard(days: Int) =
    Scoped(_.Puzzle.Read) { implicit req => me =>
      implicit val lang = reqLang
      JsonOptionOk {
        env.puzzle.dashboard(me, days) map2 { env.puzzle.jsonView.dashboardJson(_, days) }
      }
    }

  private val apiReplayRateLimit =
    new lila.memo.RateLimit[lila.user.User.ID](10, 1.minute, key = "puzzle.replay.api")

  def apiReplay(days: Int, themeKey: String) =
    Auth { implicit ctx => me =>
      PuzzleDashboard.getClosestDay(days) ?? { checkedDays =>
        apiReplayRateLimit(me.id) {
          env.puzzle.replay.current(me, checkedDays, PuzzleTheme.findOrAny(themeKey).key) map {
            replay => JsonOk(env.puzzle.jsonView.replayApi(replay))
          }
        }(rateLimitedFu)
      }
    }

  def dashboard(days: Int, path: String = "home") =
    Auth { implicit ctx => me =>
      get("u")
        .ifTrue(isGranted(_.Hunter))
        .??(env.user.repo.named)
        .map(_ | me)
        .flatMap { user =>
          env.puzzle.dashboard(user, days) map { dashboard =>
            path match {
              case "dashboard" => Ok(views.html.puzzle.dashboard.home(user, dashboard, days))
              case "improvementAreas" =>
                Ok(views.html.puzzle.dashboard.improvementAreas(user, dashboard, days))
              case "strengths" => Ok(views.html.puzzle.dashboard.strengths(user, dashboard, days))
              case _ =>
                Redirect(
                  s"${routes.Puzzle.dashboard(days, "dashboard")}${(user != me) ?? s"?u=${user.username}"}",
                )
            }
          }
        }
    }

  def replay(days: Int, themeKey: String) =
    Auth { implicit ctx => me =>
      val theme         = PuzzleTheme.findOrAny(themeKey)
      val checkedDayOpt = PuzzleDashboard.getClosestDay(days)
      env.puzzle.replay(me, checkedDayOpt, theme.key) flatMap {
        case None                   => Redirect(routes.Puzzle.dashboard(days, "home")).fuccess
        case Some((puzzle, replay)) => renderShow(puzzle, theme, themeView = true, replay.some)
      }
    }

  def history(page: Int) =
    Auth { implicit ctx => me =>
      get("u")
        .ifTrue(isGranted(_.Hunter))
        .??(env.user.repo.named)
        .map(_ | me)
        .flatMap { user =>
          env.puzzle.history(user, page) map { history =>
            Ok(views.html.puzzle.history(user, history))
          }
        }
    }

  def newPuzzlesForm =
    Auth { implicit ctx => _ =>
      Ok(html.puzzle.form(env.puzzle.forms.newPuzzles)).fuccess
    }

  // each submitted position costs one credit
  private val uploadRateLimit =
    new lila.memo.RateLimit[lila.user.User.ID](30, 1.day, key = "puzzle.upload")

  def addPuzzles =
    AuthBody { implicit ctx => me =>
      implicit val body = ctx.body
      val form          = env.puzzle.forms.newPuzzles.bindFromRequest()
      form.fold(
        err => BadRequest(html.puzzle.form(err)).fuccess,
        { case (sfensStr, source) =>
          val (sfens, overLimit) =
            augmentString(sfensStr).linesIterator
              .filter(_.trim.nonEmpty)
              .map(shogi.format.forsyth.Sfen.clean)
              .toList
              .splitAt(5)
          uploadRateLimit(me.id, cost = sfens.size) {
            env.shoginet.api.addPuzzles(sfens, source, me.id) map { invalid =>
              val refused = invalid ::: overLimit
              if (refused.isEmpty) Redirect(routes.Puzzle.submitted())
              else
                BadRequest(
                  html.puzzle.form(
                    env.puzzle.forms.newPuzzles
                      .fill(refused.map(_.value).mkString("\n") -> source)
                      .withGlobalError("puzzle:sfensRefusedX", 5),
                  ),
                )
            }
          } {
            TooManyRequests(
              html.puzzle.form(
                form.withGlobalError("puzzle:tooManySubmittedX", 30),
              ),
            ).fuccess
          }
        },
      )
    }

  def submitted(name: Option[String], page: Int) =
    Open { implicit ctx =>
      val fixed = name.map(_.trim).filter(_.nonEmpty)
      fixed.fold(fuccess(ctx.me))(env.user.repo.enabledNamed) flatMap { userOpt =>
        userOpt ?? { u =>
          (env.puzzle.api.puzzle.submitted(u, page) zip env.shoginet.api.queuedPuzzles(
            u.id,
          )) dmap some
        } map { case res =>
          Ok(views.html.puzzle.submitted(~fixed, userOpt, res.map(_._1), res.map(_._2)))
        }
      }
    }

  // generous: the UI allows one report per puzzle, and repeat open reports are dropped anyway
  private val reportRateLimit =
    new lila.memo.RateLimit[lila.user.User.ID](30, 1.hour, key = "puzzle.report")

  def reportCreate =
    AuthBody { implicit ctx => me =>
      NoBot {
        implicit val body = ctx.body
        env.puzzle.forms.report
          .bindFromRequest()
          .fold(
            _ => BadRequest.fuccess,
            { case (puzzleId, text) =>
              Puz.toId(puzzleId).fold(fuFalse)(env.puzzle.api.puzzle.exists) flatMap {
                case false => BadRequest.fuccess
                case true =>
                  reportRateLimit(me.id) {
                    env.puzzle.api.report.create(Puz.Id(puzzleId), text, me.id) inject jsonOkResult
                  }(rateLimitedFu)
              }
            },
          )
      }
    }

  def reportClose(id: String, puzzle: Option[String], close: Boolean) =
    Secure(_.Puzzles) { _ => me =>
      env.puzzle.api.report.close(id, close) flatMap {
        _ ?? { report =>
          env.mod.logApi.puzzleReport(lila.report.Mod(me), report.puzzle.value, close)
        }
      } inject Redirect(
        puzzle.fold(routes.Puzzle.reportList(1, !close)) { pid =>
          routes.Puzzle.reportOfPuzzle(pid, 1)
        },
      )
    }

  def reportList(page: Int, closed: Boolean) =
    Secure(_.Puzzles) { implicit ctx => _ =>
      env.puzzle.api.report.list(page, closed) map { res =>
        views.html.puzzle.report(res, Right(closed))
      }
    }

  def reportOfPuzzle(id: String, page: Int) =
    Secure(_.Puzzles) { implicit ctx => _ =>
      env.puzzle.api.report.ofPuzzle(Puz.Id(id), page) map { res =>
        views.html.puzzle.report(res, Left(Puz.Id(id)))
      }
    }

  // select a bunch of puzzles for offline use
  // or get a single puzzle I guess
  def mobileShow(themeOrId: String) =
    Open { implicit ctx =>
      negotiate(
        html = notFound,
        json = NoBotJson {
          PuzzleTheme.find(themeOrId) match {
            case None if themeOrId.sizeIs == Puz.idSize =>
              OptionFuResult(env.puzzle.api.puzzle find Puz.Id(themeOrId)) { puz =>
                setCasualIfUnplayed(puz) >>
                  Ok(env.puzzle.jsonView.mobile(Seq(puz), PuzzleTheme.mix, ctx.me)).fuccess
              }
            case themeOpt =>
              batch(
                themeOpt.getOrElse(PuzzleTheme.mix),
                getInt("nb"),
                get("difficulty").flatMap(PuzzleDifficulty.find),
              ) dmap { Ok(_) }
          }
        },
      )
    }

  // a batch without the puzzles the app already has
  def mobileBatch(themeStr: String) =
    OpenBody { implicit ctx =>
      implicit val req = ctx.body
      negotiate(
        html = notFound,
        json = NoBotJson {
          env.puzzle.forms.mobile.batch
            .bindFromRequest()
            .fold(
              jsonFormError,
              data =>
                batch(
                  PuzzleTheme findOrAny themeStr,
                  data.nb,
                  data.difficulty,
                  data.exclude,
                ) dmap { Ok(_) },
            )
        },
      )
    }

  // tell the server about puzzles solved while offline
  val maxOfflineBatch = 30
  def mobileSolve =
    OpenBody { implicit ctx =>
      implicit val req = ctx.body
      negotiate(
        html = notFound,
        json = NoBotJson {
          env.puzzle.forms.mobile.solutions
            .bindFromRequest()
            .fold(
              jsonFormError,
              solutions =>
                ctx.me match {
                  case Some(me) =>
                    env.puzzle.finisher.batch(
                      me.id,
                      solutions.take(maxOfflineBatch),
                    ) map {
                      _.map { case (round, rDiff) =>
                        env.puzzle.jsonView.roundJsonApi(round, rDiff)
                      }
                    } dmap { JsonOk(_) }
                  case None =>
                    env.puzzle.finisher.batchIncPuzzlePlays(
                      solutions.take(maxOfflineBatch).flatMap(sol => Puz.toId(sol.id)),
                    ) inject JsonOk(JsArray.empty)
                },
            )
        },
      )
    }

  private val maxBatch = 50

  private def batch(
      theme: PuzzleTheme,
      nbOpt: Option[Int],
      difficulty: Option[PuzzleDifficulty],
      exclude: Set[Puz.Id] = Set.empty,
  )(implicit ctx: Context) = {
    val nb = nbOpt.map(_ atLeast 1 atMost maxBatch)
    if (nb.isEmpty && difficulty.isEmpty && exclude.isEmpty) env.puzzle.batch.nextFor(ctx.me, theme)
    else
      env.puzzle.batch.select(
        ctx.me,
        theme,
        difficulty | PuzzleDifficulty.default,
        nb | env.puzzle.batch.calculateMax(ctx.me, theme),
        exclude,
      )
  } map { puzzles =>
    env.puzzle.jsonView.mobile(puzzles, theme, ctx.me)
  }

}
