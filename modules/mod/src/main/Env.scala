package lila.mod

import play.api.Configuration

import akka.actor._
import com.softwaremill.macwire._
import io.methvin.play.autoconfig._

import lila.common.config._
import lila.user.User

@Module
private class ModConfig(
    @ConfigName("actor.name") val actorName: String,
    @ConfigName("boosting.nb_games_to_mark") val boostingNbGamesToMark: Int,
    @ConfigName("boosting.ratio_games_to_mark") val boostingRatioToMark: Double,
)

@Module
final class Env(
    appConfig: Configuration,
    db: lila.db.Db,
    reporter: lila.hub.actors.Report,
    shoginet: lila.hub.actors.Shoginet,
    perfStat: lila.perfStat.Env,
    reportApi: lila.report.ReportApi,
    lightUserApi: lila.user.LightUserApi,
    securityApi: lila.security.SecurityApi,
    tournamentApi: lila.tournament.TournamentApi,
    gameRepo: lila.game.GameRepo,
    analysisRepo: lila.analyse.AnalysisRepo,
    userRepo: lila.user.UserRepo,
    simulEnv: lila.simul.Env,
    chatApi: lila.chat.ChatApi,
    notifyApi: lila.notify.NotifyApi,
    historyApi: lila.history.HistoryApi,
    rankingApi: lila.user.RankingApi,
    noteApi: lila.user.NoteApi,
    cacheApi: lila.memo.CacheApi,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    system: ActorSystem,
) {

  private val config = appConfig.get[ModConfig]("mod")(AutoConfig.loader)

  private def scheduler = system.scheduler

  private lazy val logRepo        = new ModlogRepo(db(CollName("modlog")))
  private lazy val assessmentRepo = new AssessmentRepo(db(CollName("player_assessment")))
  private lazy val historyRepo    = new HistoryRepo(db(CollName("mod_gaming_history")))

  lazy val logApi = wire[ModlogApi]

  lazy val impersonate = wire[ImpersonateApi]

  private lazy val notifier = wire[ModNotifier]

  private lazy val ratingRefund = wire[RatingRefund]

  lazy val publicChat = wire[PublicChat]

  lazy val api: ModApi = wire[ModApi]

  private lazy val boosting = new BoostingApi(
    modApi = api,
    collBoosting = db(CollName("boosting")),
    nbGamesToMark = config.boostingNbGamesToMark,
    ratioGamesToMark = config.boostingRatioToMark,
  )

  lazy val assessApi = wire[AssessApi]

  lazy val gamify = wire[Gamify]

  lazy val search = wire[UserSearch]

  lazy val inquiryApi = wire[InquiryApi]

  // api actor
  lila.common.Bus.subscribe(
    system.actorOf(
      Props(new Actor {
        def receive = {
          case lila.analyse.actorApi.AnalysisReady(game, analysis) =>
            assessApi.onAnalysisReady(game, analysis).unit
          case lila.game.actorApi.FinishGame(game, senteUserOption, goteUserOption)
              if !game.aborted =>
            import cats.implicits._
            (senteUserOption, goteUserOption) mapN { (senteUser, goteUser) =>
              boosting.check(game, senteUser, goteUser) >>
                assessApi.onGameReady(game, senteUser, goteUser)
            }
            if (game.status == shogi.Status.Cheat)
              game.loserUserId foreach { logApi.cheatDetected(_, game.id) }
          case lila.hub.actorApi.mod.ChatTimeout(mod, user, reason, text) =>
            logApi.chatTimeout(mod, user, reason, text).unit
          case lila.hub.actorApi.security.GCImmediateSb(userId) =>
            reportApi getSuspect userId orFail s"No such suspect $userId" foreach { sus =>
              reportApi.getLishogiMod foreach { mod =>
                api.setTroll(mod, sus, value = true)
              }
            }
          case lila.hub.actorApi.security.GarbageCollect(userId) =>
            reportApi getSuspect userId orFail s"No such suspect $userId" foreach { sus =>
              // GC can be aborted by reverting the initial SB mark
              sus.user.marks.troll ?? {
                api.garbageCollect(sus) >> publicChat.delete(sus)
              }
            }
          case lila.hub.actorApi.mod.AutoWarning(userId, subject) =>
            logApi.modMessage(User.lishogiId, userId, subject).unit
          case lila.hub.actorApi.mod.Alert(msg) =>
            logApi.alert(msg).unit
        }
      }),
      name = config.actorName,
    ),
    "finishGame",
    "analysisReady",
    "garbageCollect",
    "playban",
    "autoWarning",
    "alert",
  )
}
