package controllers

import java.nio.charset.StandardCharsets.UTF_8
import scala.concurrent.duration._

import play.api.data.Form
import play.api.data.Forms._
import play.api.libs.json._
import play.api.mvc._
import views._

import akka.util.ByteString

import lila.api.Context
import lila.app._
import lila.chat.Chat
import lila.common.HTTPRequest
import lila.common.IpAddress
import lila.common.String.getBytesShiftJis
import lila.common.paginator.Paginator
import lila.common.paginator.PaginatorJson
import lila.study.Chapter
import lila.study.JsonView.JsData
import lila.study.Study.WithChapter
import lila.study.StudyPager.Lang
import lila.study.StudyPager.Order
import lila.study.actorApi.Who
import lila.study.{ Study => StudyModel }

final class Study(
    env: Env,
    userAnalysisC: => UserAnalysis,
    exportC: => Export,
) extends LilaController(env) {

  private val SearchRateLimitPerIP = new lila.memo.RateLimit[IpAddress](
    credits = 50,
    duration = 5.minutes,
    key = "search.study.ip",
    enforce = env.net.rateLimit.value,
  )

  def search(text: String, page: Int) =
    OpenBody { implicit ctx =>
      Reasonable(page) {
        if (text.trim.isEmpty)
          env.study.pager
            .all(ctx.me, Lang.default, Order.default, page)
            .dmap(reasonablePages(_)) flatMap { pag =>
            negotiate(
              html = Ok(html.study.list.all(pag, Lang.default, Order.default)).fuccess,
              json = apiStudies(pag),
            )
          }
        else
          SearchRateLimitPerIP(HTTPRequest lastRemoteAddress ctx.req) {
            env.studySearch(ctx.me)(text, page).dmap(reasonablePages(_)) flatMap { pag =>
              negotiate(
                html = Ok(html.study.list.search(pag, text)).fuccess,
                json = apiStudies(pag),
              )
            }
          }(rateLimitedFu)
      }
    }

  def allDefault(page: Int) = all(Lang.default, Order.Hot.key, page)

  def all(lang: String, order: String, page: Int) =
    Open { implicit ctx =>
      Reasonable(page) {
        Order(order) match {
          case Order.Oldest => Redirect(routes.Study.allDefault(page)).fuccess
          case order =>
            env.study.pager.all(ctx.me, lang, order, page).dmap(reasonablePages(_)) flatMap { pag =>
              negotiate(
                html = Ok(html.study.list.all(pag, lang, order)).fuccess,
                json = apiStudies(pag),
              )
            }
        }
      }
    }

  def byOwnerDefault(username: String, page: Int) =
    byOwner(username, Lang.default, Order.default.key, page)

  def byOwner(username: String, lang: String, order: String, page: Int) =
    Open { implicit ctx =>
      env.user.repo.named(username).flatMap {
        _.fold(notFound(ctx)) { owner =>
          env.study.pager.byOwner(owner, ctx.me, lang, Order(order), page) flatMap { pag =>
            negotiate(
              html = Ok(html.study.list.byOwner(pag, lang, Order(order), owner)).fuccess,
              json = apiStudies(pag),
            )
          }
        }
      }
    }

  def mine(lang: String, order: String, page: Int) =
    Auth { implicit ctx => me =>
      env.study.pager.mine(me, lang, Order(order), page) flatMap { pag =>
        negotiate(
          html = env.study.topicApi.userTopics(me.id) map { topics =>
            Ok(html.study.list.mine(pag, lang, Order(order), me, topics))
          },
          json = apiStudies(pag),
        )
      }
    }

  def minePublic(lang: String, order: String, page: Int) =
    Auth { implicit ctx => me =>
      env.study.pager.minePublic(me, lang, Order(order), page) flatMap { pag =>
        negotiate(
          html = Ok(html.study.list.minePublic(pag, lang, Order(order), me)).fuccess,
          json = apiStudies(pag),
        )
      }
    }

  def minePrivate(lang: String, order: String, page: Int) =
    Auth { implicit ctx => me =>
      env.study.pager.minePrivate(me, lang, Order(order), page) flatMap { pag =>
        negotiate(
          html = Ok(html.study.list.minePrivate(pag, lang, Order(order), me)).fuccess,
          json = apiStudies(pag),
        )
      }
    }

  def mineMember(lang: String, order: String, page: Int) =
    Auth { implicit ctx => me =>
      env.study.pager.mineMember(me, lang, Order(order), page) flatMap { pag =>
        negotiate(
          html = env.study.topicApi.userTopics(me.id) map { topics =>
            Ok(html.study.list.mineMember(pag, lang, Order(order), me, topics))
          },
          json = apiStudies(pag),
        )
      }
    }

  def mineLikes(lang: String, order: String, page: Int) =
    Auth { implicit ctx => me =>
      env.study.pager.mineLikes(me, lang, Order(order), page) flatMap { pag =>
        negotiate(
          html = Ok(html.study.list.mineLikes(pag, lang, Order(order))).fuccess,
          json = apiStudies(pag),
        )
      }
    }

  def minePostGameStudies(lang: String, order: String, page: Int) =
    Auth { implicit ctx => me =>
      env.study.pager.minePostGameStudies(me, lang, Order(order), page) flatMap { pag =>
        negotiate(
          html = Ok(html.study.list.minePostGameStudies(pag, lang, Order(order))).fuccess,
          json = apiStudies(pag),
        )
      }
    }

  def postGameStudiesOfDefault(gameId: String, page: Int) =
    postGameStudiesOf(gameId, Lang.default, Order.default.key, page)

  def postGameStudiesOf(gameId: String, lang: String, order: String, page: Int) =
    Open { implicit ctx =>
      env.study.pager.postGameStudiesOf(gameId.take(8), ctx.me, lang, Order(order), page) flatMap {
        pag =>
          negotiate(
            html = Ok(
              html.study.list.postGameStudiesOf(gameId.take(8), pag, lang, Order(order)),
            ).fuccess,
            json = apiStudies(pag),
          )
      }
    }

  def byTopic(name: String, lang: String, order: String, page: Int) =
    Open { implicit ctx =>
      lila.study.StudyTopic fromStr name match {
        case None => notFound
        case Some(topic) =>
          env.study.pager.byTopic(topic, ctx.me, lang, Order(order), page) zip
            ctx.me.??(u => env.study.topicApi.userTopics(u.id) dmap some) map {
              case (pag, topics) =>
                Ok(html.study.topic.show(topic, pag, lang, Order(order), topics))
            }
      }
    }

  private def apiStudies(pager: Paginator[StudyModel.WithChaptersAndLiked]) = {
    implicit val pagerWriter = Writes[StudyModel.WithChaptersAndLiked] { s =>
      env.study.jsonView.pagerData(s)
    }
    Ok(
      Json.obj(
        "paginator" -> PaginatorJson(pager),
      ),
    ).fuccess
  }

  private def showQuery(
      id: StudyModel.Id,
      chapterId: Option[Chapter.Id] = none,
  )(query: => Fu[Option[WithChapter]])(implicit ctx: Context): Fu[Result] =
    OptionFuResult {
      env.study.studyRepo.exists(id) flatMap {
        _ ?? env.study.version(id).flatMap { v => query.dmap2(v -> _) }
      }
    } { case (sVersion, oldSc) =>
      CanViewResult(oldSc.study) {
        for {
          (sc, data) <- getJsonData(oldSc, requested = chapterId.filter(oldSc.chapter.id ==))
          res <- negotiate(
            html =
              for {
                chat    <- chatOf(sc.study)
                streams <- streamsOf(sc.study)
                adminMember <- isGranted(_.StudyAdmin) ?? ctx.userId.?? {
                  env.study.api.isAdminMember(sc.study, _)
                }
              } yield Ok(
                html.study.show(sc, data, chat, sVersion, streams, adminMember),
              ).enableSharedArrayBuffer,
            json = chatOf(sc.study).map { chatOpt =>
              Ok(
                Json.obj(
                  "study" -> data.study
                    .add("chat" -> chatOpt.map { c =>
                      lila.chat.JsonView.mobile(
                        chat = c.chat,
                        writeable = ctx.userId.??(sc.study.canChat),
                      )
                    })
                    .add("socketVersion" -> sVersion.value.some),
                  "analysis" -> data.analysis,
                ),
              )
            },
          )
        } yield res
      }
    } dmap (_.noCache)

  private[controllers] def getJsonData(
      sc: WithChapter,
      requested: Option[Chapter.Id],
  )(implicit ctx: Context): Fu[(WithChapter, JsData)] =
    for {
      chapters                <- env.study.chapterRepo.orderedMetadataByStudy(sc.study.id)
      (study, resetToChapter) <- env.study.api.resetIfOld(sc.study, chapters, requested)
      chapter = resetToChapter | sc.chapter
      _ <- env.user.lightUserApi preloadMany study.members.ids.toList
      _ = if (HTTPRequest isSynchronousHttp ctx.req) env.study.studyRepo.incViews(study)
      pov = userAnalysisC.makePov(
        chapter.root.sfen.some,
        chapter.setup.variant,
        chapter.setup.fromNotation,
      )
      analysis <- chapter.serverEval.exists(_.done) ?? {
        def byId(id: String) =
          env.analyse.analyser.byId(id, chapter.setup.variant, chapter.root.sfen.some)
        chapter.setup.gameId
          .ifTrue(chapter.isFirstGameRootChapter)
          .fold(byId(chapter.id.value)) { gameId =>
            byId(gameId)
              .map2(_.copy(id = chapter.id.value, studyId = sc.study.id.value.some))
          }
      }
      baseData = env.round.jsonView.userAnalysisJson(
        pov,
        ctx.pref,
        chapter.setup.orientation,
        owner = false,
        me = ctx.me,
      )
      studyJson <- env.study.jsonView(study, chapters, chapter, ctx.me)
    } yield WithChapter(study, chapter) -> JsData(
      study = studyJson,
      analysis = baseData
        .add(
          "treeParts" -> lila.study.JsonView.partitionTreeJsonWriter
            .writes(
              chapter.root,
            )
            .some,
        )
        .add("analysis" -> analysis.map { lila.study.ServerEval.toJson(chapter, _) })
        // moves from notation only have the time spent, the time remaining is based on this
        .add("clock" -> chapter.setup.fromNotation ?? {
          lila.game.clock.NotationClock
            .config(chapter.tags)
            .map(c => lila.game.JsonView.clockWriter.writes(c.toClock(pov.color)))
        }),
    )

  def show(id: String) =
    Open { implicit ctx =>
      showQuery(id) {
        if (HTTPRequest isCrawler ctx.req)
          env.study.api byIdWithFirstChapter id
        else
          env.study.api byIdWithChapter id
      }
    }

  def chapter(id: String, chapterId: String) =
    Open { implicit ctx =>
      showQuery(id, Chapter.Id(chapterId).some)(env.study.api.byIdWithChapter(id, chapterId))
    }

  def chapterMeta(id: String, chapterId: String) =
    Open { implicit ctx =>
      OptionFuResult(env.study.api byId id) { study =>
        CanViewResult(study) {
          OptionResult(env.study.chapterRepo.byIdAndStudy(chapterId, study.id)) { chapter =>
            Ok(env.study.jsonView.chapterConfig(chapter))
          }
        }
      }
    }

  private[controllers] def chatOf(study: lila.study.Study)(implicit ctx: Context) = {
    !ctx.kid // no public chats for kids
  } ?? env.chat.api
    .findMine(Chat.Id(study.id.value), ctx.me)
    .dmap(some)
    .mon(_.chat.fetch("study"))

  def createAs =
    AuthBody { implicit ctx => me =>
      implicit val req = ctx.body
      lila.study.StudyForm.importGame.form
        .bindFromRequest()
        .fold(
          _ => Redirect(routes.Study.byOwnerDefault(me.username)).fuccess,
          data =>
            for {
              owner   <- env.study.studyRepo.recentByOwner(me.id, 50)
              contrib <- env.study.studyRepo.recentByContributor(me.id, 50)
              res <-
                if (owner.isEmpty && contrib.isEmpty) createStudy(data, me)
                else Ok(html.study.create(data, owner, contrib)).fuccess
            } yield res,
        )
    }

  def create =
    AuthBody { implicit ctx => me =>
      implicit val req = ctx.body
      lila.study.StudyForm.importGame.form
        .bindFromRequest()
        .fold(
          _ => Redirect(routes.Study.byOwnerDefault(me.username)).fuccess,
          data => createStudy(data, me),
        )
    }

  private val CreateLimitPerUser = new lila.memo.RateLimit[lila.user.User.ID](
    credits = 30 * 3,
    duration = 24.hour,
    key = "study.create.user",
  )

  private val CreateLimitPerIP = new lila.memo.RateLimit[IpAddress](
    credits = 60 * 3,
    duration = 24.hour,
    key = "study.create.ip",
  )

  private def createStudy(data: lila.study.StudyForm.importGame.Data, me: lila.user.User)(implicit
      ctx: Context,
  ): Fu[Result] = {
    import lila.study.StudyForm.importGame.{ AsChapterOf, AsNewStudy }
    def create: Fu[Result] =
      env.study.api.importGame(lila.study.StudyMaker.ImportGame(data), me) flatMap {
        _.fold(notFound) { s =>
          Redirect(routes.Study.show(s.id.value)).fuccess
        }
      }
    // importGame falls back to a new study if the user can't contribute
    val asChapter = data.as match {
      case AsNewStudy           => fuFalse
      case AsChapterOf(studyId) => env.study.api.isContributor(studyId, me.id)
    }
    asChapter flatMap {
      case true => create
      case _    => limitCreation(me)(create)
    }
  }

  private def limitCreation(me: lila.user.User)(create: => Fu[Result])(implicit
      ctx: Context,
  ): Fu[Result] = {
    val cost = if (isGranted(_.Coach) || me.hasTitle) 1 else 3
    CreateLimitPerUser(me.id, cost = cost) {
      CreateLimitPerIP(HTTPRequest lastRemoteAddress ctx.req, cost = cost) {
        create
      }(rateLimitedFu)
    }(rateLimitedFu)
  }

  def apiCreate =
    AuthBody { implicit ctx => me =>
      implicit val req = ctx.body
      lila.study.StudyForm.api.create
        .bindFromRequest()
        .fold(
          jsonFormError,
          data =>
            limitCreation(me) {
              env.study.api.importGame(data.toImport, me) flatMap {
                _.fold(notFoundJson()) { study =>
                  JsonOk(Json.obj("id" -> study.id.value)).fuccess
                }
              }
            },
        )
    }

  private val ImportUsiLimitPerUser = new lila.memo.RateLimit[lila.user.User.ID](
    credits = 15,
    duration = 1.minute,
    key = "study.import.usi.user",
  )

  def apiImportUsi(id: String) =
    AuthBody { implicit ctx => me =>
      implicit val req = ctx.body
      AsContributor(id, me) { study =>
        ImportUsiLimitPerUser(me.id) {
          lila.study.StudyForm.api.importUsi
            .bindFromRequest()
            .fold(
              jsonFormError,
              data =>
                data.line.fold(
                  err => BadRequest(jsonError(err)).fuccess,
                  line =>
                    env.study.api.importUsi(study.id, line, data.toChapterData)(apiWho(me)) map {
                      _.fold(BadRequest(jsonError("Too many chapters"))) { chapter =>
                        JsonOk(Json.obj("chapters" -> Json.arr(Json.obj("id" -> chapter.id.value))))
                      }
                    },
                ),
            )
        }(rateLimitedFu)
      }
    }

  def apiDeleteChapter(id: String, chapterId: String) =
    Auth { _ => me =>
      AsContributor(id, me) { study =>
        env.study.chapterRepo.byIdAndStudy(chapterId, study.id) flatMap {
          _.fold(notFoundJson()) { chapter =>
            env.study.api.deleteChapter(study.id, chapter.id)(apiWho(me)) inject NoContent
          }
        }
      }
    }

  private def apiWho(me: lila.user.User) = Who(me.id, lila.socket.Socket.Sri(""))

  private def AsContributor(id: StudyModel.Id, me: lila.user.User)(
      f: StudyModel => Fu[Result],
  ): Fu[Result] =
    env.study.api.byId(id) flatMap {
      case None                                      => notFoundJson("No such study")
      case Some(study) if study.canContribute(me.id) => f(study)
      case _ => Forbidden(jsonError("Not a contributor")).fuccess
    }

  def postGameStudyWithOpponent(gameId: String) =
    AuthBody { implicit ctx => me =>
      env.study.postGameStudyApi.getGameOfUser(gameId, me) flatMap {
        _.fold(
          BadRequest(
            jsonError(lila.i18n.I18nKeys.study.gameNotFinishedOrNotPlayer.txt()),
          ).fuccess,
        ) { g =>
          env.study.postGameStudyApi.studyWithOpponent(g) map { sid =>
            Redirect(routes.Study.show(sid.value))
          }
        }
      }
    }

  private val PostGameStudyPerUser = new lila.memo.RateLimit[lila.user.User.ID](
    credits = 10,
    duration = 30.minute,
    key = "study.post_game_study.user",
  )

  def postGameStudy =
    AuthBody { implicit ctx => me =>
      PostGameStudyPerUser(me.id) {
        implicit val req = ctx.body
        lila.study.StudyForm.postGameStudy.form
          .bindFromRequest()
          .fold(
            err => BadRequest(err.toString).fuccess,
            data =>
              for {
                gameOpt  <- env.study.postGameStudyApi.getGame(data.gameId)
                invitedV <- env.study.postGameStudyApi.getInvitedUser(data.invitedUsername, me)
                res <- gameOpt.fold(
                  BadRequest(jsonError(lila.i18n.I18nKeys.study.gameNotFinished.txt())).fuccess,
                ) { game =>
                  invitedV.fold(
                    e => BadRequest(jsonError(e.take(200))).fuccess,
                    invited =>
                      env.study.postGameStudyApi
                        .study(game, data.orientation, invited, me)
                        .map(sid =>
                          Ok(Json.obj("redirect" -> routes.Study.show(sid.value).url)),
                        ), // I want to handle the redirect myself
                  )
                }
              } yield (res),
          )
      }(rateLimitedFu)
    }

  def delete(id: String) =
    Auth { _ => me =>
      env.study.api.byIdAndOwner(id, me) flatMap {
        _ ?? env.study.api.delete
      } inject Redirect(routes.Study.mine(Lang.default, Order.Hot.key))
    }

  def clearChat(id: String) =
    Auth { _ => me =>
      env.study.api.isOwner(id, me) flatMap {
        _ ?? env.chat.api.clear(Chat.Id(id), _.Study)
      } inject Redirect(routes.Study.show(id))
    }

  def importNotation(id: String) =
    AuthBody { implicit ctx => me =>
      implicit val req = ctx.body
      get("sri") ?? { sri =>
        lila.study.StudyForm.importNotation.form
          .bindFromRequest()
          .fold(
            jsonFormError,
            data =>
              env.study.api.importNotations(
                StudyModel.Id(id),
                data.toChapterDatas,
                sticky = data.sticky,
              )(Who(me.id, lila.socket.Socket.Sri(sri))),
          )
      }
    }

  // Cost is the number of chapters in the request, so a single request
  // containing up to 64 games cannot be repeated in a burst.
  private val ApiImportLimitPerUser = lila.memo.RateLimit.composite[lila.user.User.ID](
    key = "study.api_import.user",
    enforce = env.net.rateLimit.value,
  )(
    ("fast", 64, 1.minute),
    ("slow", 256, 1.hour),
  )

  private val ApiImportLimitPerIP = lila.memo.RateLimit.composite[IpAddress](
    key = "study.api_import.ip",
    enforce = env.net.rateLimit.value,
  )(
    ("fast", 128, 1.minute),
    ("slow", 512, 1.hour),
  )

  private val rateLimitedImportFu =
    fuccess(rateLimited(jsonError("Too many study imports, try again later")))

  def apiImportKif(id: String) = apiImportNotation(id, "kif")
  def apiImportCsa(id: String) = apiImportNotation(id, "csa")
  def apiImportNotation(id: String, field: String) =
    ScopedBody(_.Study.Write) { implicit req => me =>
      Form(single(field -> nonEmptyText))
        .bindFromRequest()
        .fold(
          _ => BadRequest(jsonError(s"Missing or empty '$field' field")).fuccess,
          notation => {
            val notations = lila.study.MultiNotation
              .split(notation, max = StudyModel.maxChapters)
              .value
            // Charge before parsing/importing, so rejected bursts cost no CPU.
            ApiImportLimitPerUser(me.id, cost = notations.size) {
              ApiImportLimitPerIP(HTTPRequest lastRemoteAddress req, cost = notations.size) {
                env.study.api
                  .importNotationsApi(StudyModel.Id(id), notations)(
                    lila.study.actorApi.Who(me.id, lila.socket.Socket.Sri("")),
                  ) map {
                  case Left(lila.study.ImportNotationsError.NotFound) =>
                    notFoundJsonSync()
                  case Left(lila.study.ImportNotationsError.Forbidden) =>
                    Forbidden(
                      jsonError("You don't have permission to add chapters to this study"),
                    )
                  case Left(lila.study.ImportNotationsError.StudyFull) =>
                    BadRequest(
                      jsonError(
                        s"This study already has the maximum of ${StudyModel.maxChapters} chapters",
                      ),
                    )
                  case Left(lila.study.ImportNotationsError.Invalid(message)) =>
                    BadRequest(jsonError(message))
                  case Right(chapters) =>
                    Ok(
                      Json.obj(
                        "studyId" -> id,
                        "chapters" -> chapters.map { c =>
                          Json.obj("id" -> c.id.value, "name" -> c.name.value)
                        },
                      ),
                    )
                }
              }(rateLimitedImportFu)
            }(rateLimitedImportFu)
          },
        )
    }

  def admin(id: String) =
    Secure(_.StudyAdmin) { _ => me =>
      env.study.api.adminInvite(id, me) inject Redirect(routes.Study.show(id))
    }

  def embed(id: String, chapterId: String) =
    Action.async { implicit req =>
      env.study.api.byIdWithChapter(id, chapterId).map(_.filterNot(_.study.isPrivate)) flatMap {
        _.fold(embedNotFound) { case WithChapter(study, chapter) =>
          for {
            chapters <- env.study.chapterRepo.idNames(study.id)
            studyJson = env.study.jsonView.embed(
              study,
              chapter,
              chapters,
            )
            setup       = chapter.setup
            initialSfen = chapter.root.sfen.some
            pov         = userAnalysisC.makePov(initialSfen, setup.variant)
            baseData = env.round.jsonView.userAnalysisJson(
              pov,
              lila.pref.Pref.default,
              setup.orientation,
              owner = false,
              me = none,
            )
            analysis = baseData ++ Json.obj(
              "treeParts" -> lila.study.JsonView.partitionTreeJsonWriter.writes(
                chapter.root,
              ),
            )
            data = JsData(study = studyJson, analysis = analysis)
            result <- negotiate(
              html = Ok(html.study.embed(study, chapter, data)).fuccess,
              json = Ok(Json.obj("study" -> data.study, "analysis" -> data.analysis)).fuccess,
            )
          } yield result
        }
      } dmap (_.noCache)
    }

  private def embedNotFound(implicit req: RequestHeader): Fu[Result] =
    fuccess(NotFound(html.study.embed.notFound))

  def cloneStudy(id: String) =
    Auth { implicit ctx => _ =>
      OptionFuResult(env.study.api.byId(id)) { study =>
        CanViewResult(study) {
          Ok(html.study.clone(study)).fuccess
        }
      }
    }

  private val CloneLimitPerUser = new lila.memo.RateLimit[lila.user.User.ID](
    credits = 10 * 3,
    duration = 24.hour,
    key = "study.clone.user",
  )

  private val CloneLimitPerIP = new lila.memo.RateLimit[IpAddress](
    credits = 20 * 3,
    duration = 24.hour,
    key = "study.clone.ip",
  )

  def cloneApply(id: String) =
    Auth { implicit ctx => me =>
      val cost = if (isGranted(_.Coach) || me.hasTitle) 1 else 3
      CloneLimitPerUser(me.id, cost = cost) {
        CloneLimitPerIP(HTTPRequest lastRemoteAddress ctx.req, cost = cost) {
          OptionFuResult(env.study.api.byId(id)) { prev =>
            CanViewResult(prev) {
              env.study.api.clone(me, prev) map { study =>
                Redirect(routes.Study.show((study | prev).id.value))
              }
            }
          }
        }(rateLimitedFu)
      }(rateLimitedFu)
    }

  private val NotationRateLimitPerIp = new lila.memo.RateLimit[IpAddress](
    credits = 30,
    duration = 1.minute,
    key = "export.study.notation.ip",
  )

  def notation(id: String, csa: Boolean = false) =
    Open { implicit ctx =>
      NotationRateLimitPerIp(HTTPRequest lastRemoteAddress ctx.req) {
        OptionFuResult(env.study.api byId id) { study =>
          CanViewResult(study) {
            lila.mon.notation.study.increment()
            val flags = requestNotationFlags(ctx.req, csa)
            val possible = fuccess(!flags.csa) >>| env.study.chapterRepo
              .orderedMetadataByStudy(study.id)
              .map(_.forall(_.setup.variant.standard))
            possible map {
              case true =>
                Ok.chunked(
                  env.study
                    .notationDump(study, flags)
                    .map(c => ByteString(encodeNotation(c, flags))),
                ).withHeaders(
                  noProxyBufferHeader,
                  CONTENT_DISPOSITION -> s"attachment; filename=${env.study.notationDump filename study}${fileType(flags)}",
                ).as(notationContentType)
              case _ => csaVariantError
            }
          }
        }
      }(rateLimitedFu)
    }

  def chapterNotation(id: String, chapterId: String, csa: Boolean = false) =
    Open { implicit ctx =>
      env.study.api.byIdWithChapter(id, chapterId) flatMap {
        _.fold(notFound) { case WithChapter(study, chapter) =>
          CanViewResult(study) {
            lila.mon.notation.studyChapter.increment()
            val flags = requestNotationFlags(ctx.req, csa)
            if (flags.csa && !chapter.setup.variant.standard) csaVariantError.fuccess
            else {
              val content = env.study.notationDump.ofChapter(study, flags)(chapter).toString
              Ok(encodeNotation(content, flags))
                .withHeaders(
                  CONTENT_DISPOSITION -> s"attachment; filename=${env.study.notationDump
                      .filename(study, chapter)}${fileType(flags)}",
                )
                .as(notationContentType)
                .fuccess
            }
          }
        }
      }
    }

  private def csaVariantError = BadRequest("CSA doesn't support variants")

  private def encodeNotation(
      content: String,
      flags: lila.study.NotationDump.WithFlags,
  ): Array[Byte] =
    if (flags.shiftJis) getBytesShiftJis(content) else content.getBytes(UTF_8)

  private def fileType(flags: lila.study.NotationDump.WithFlags): String =
    if (flags.csa) ".csa" else ".kif"

  private def requestNotationFlags(req: RequestHeader, csa: Boolean) =
    lila.study.NotationDump.WithFlags(
      csa = getBoolOpt("csa", req) | csa,
      comments = getBoolOpt("comments", req) | true,
      variations = getBoolOpt("variations", req) | true,
      shiftJis = getBoolOpt("shiftJis", req) | false,
      clocks = getBoolOpt("clocks", req) | true,
    )

  def chapterGif(id: String, chapterId: String) =
    Open { implicit ctx =>
      env.study.api.byIdWithChapter(id, chapterId) flatMap {
        _.fold(notFound) { case WithChapter(study, chapter) =>
          CanViewResult(study) {
            if (chapter.setup.variant.standard) {
              exportC.ExportGifRateLimitGlobal(
                "-",
                msg = HTTPRequest.lastRemoteAddress(ctx.req).value,
              ) {
                env.study.gifExport.ofChapter(chapter) map { stream =>
                  Ok.chunked(stream)
                    .withHeaders(
                      noProxyBufferHeader,
                      CONTENT_DISPOSITION -> s"attachment; filename=${env.study.notationDump.filename(study, chapter)}.gif",
                    ) as "image/gif"
                }
              }(rateLimitedFu)
            } else notFound
          }
        }
      }
    }

  def topicAutocomplete =
    Open { implicit ctx =>
      get("term").filter(_.nonEmpty) match {
        case None => BadRequest("No search term provided").fuccess
        case Some(term) =>
          import lila.study.JsonView._
          env.study.topicApi.findLike(term, ctx.me.map(_.id)) map { topics =>
            Ok(Json.toJson(topics)) as JSON
          }
      }
    }

  def topics(lang: String) =
    Open { implicit ctx =>
      env.study.topicApi.popular(50) zip
        ctx.me.??(u => env.study.topicApi.userTopics(u.id) dmap some) map { case (popular, mine) =>
          val form = mine map lila.study.StudyForm.topicsForm
          Ok(html.study.topic.index(popular, mine, form, lang))
        }
    }

  def setTopics(lang: String) =
    AuthBody { implicit ctx => me =>
      implicit val req = ctx.body
      lila.study.StudyForm.topicsForm
        .bindFromRequest()
        .fold(
          _ => Redirect(routes.Study.topics(lang)).fuccess,
          topics =>
            env.study.topicApi.userTopics(me, topics) inject
              Redirect(routes.Study.topics(lang)),
        )
    }

  // list URLs from before the language segment
  def oldList(list: String, order: String) =
    Action { req =>
      Redirect(s"/study/$list/${Lang.default}/$order", req.queryString, MOVED_PERMANENTLY)
    }

  private[controllers] def CanViewResult(
      study: StudyModel,
  )(f: => Fu[Result])(implicit ctx: lila.api.Context) =
    if (canView(study)) f
    else
      negotiate(
        html = fuccess(Unauthorized(html.site.message.privateStudy(study))),
        json = fuccess(Unauthorized(jsonError("This study is now private"))),
      )

  private def canView(study: StudyModel)(implicit ctx: lila.api.Context) =
    !study.isPrivate || ctx.userId.exists(study.members.contains)

  implicit private def makeStudyId(id: String): StudyModel.Id = StudyModel.Id(id)
  implicit private def makeChapterId(id: String): Chapter.Id  = Chapter.Id(id)

  private[controllers] def streamsOf(
      study: StudyModel,
  )(implicit ctx: Context): Fu[List[lila.streamer.Stream]] =
    env.streamer.liveStreamApi.all.flatMap {
      _.streams
        .filter { s =>
          study.members.members.exists(m => s is m._2.id)
        }
        .map { stream =>
          (fuccess(ctx.me ?? stream.streamer.is) >>|
            env.study.isConnected(study.id, stream.streamer.userId)) map { _ option stream }
        }
        .sequenceFu
        .map(_.flatten)
    }
}
