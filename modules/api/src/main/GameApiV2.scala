package lila.api

import scala.concurrent.duration._

import play.api.libs.json._

import akka.stream.scaladsl._
import org.joda.time.DateTime

import shogi.Replay
import shogi.format.Tag
import shogi.format.forsyth.Sfen
import shogi.format.usi.Usi

import lila.analyse.Analysis
import lila.analyse.{ JsonView => analysisJson }
import lila.common.HTTPRequest
import lila.common.Json.jodaWrites
import lila.common.LightUser
import lila.common.config.MaxPerSecond
import lila.db.dsl._
import lila.game.Game
import lila.game.JsonView._
import lila.game.NotationDump.WithFlags
import lila.game.Query
import lila.team.GameTeams
import lila.tournament.Tournament
import lila.user.User

final class GameApiV2(
    notationDump: NotationDump,
    gameRepo: lila.game.GameRepo,
    tournamentRepo: lila.tournament.TournamentRepo,
    pairingRepo: lila.tournament.PairingRepo,
    arrangementRepo: lila.tournament.ArrangementRepo,
    playerRepo: lila.tournament.PlayerRepo,
    analysisRepo: lila.analyse.AnalysisRepo,
    bookmarkApi: lila.bookmark.BookmarkApi,
    getLightUser: LightUser.Getter,
    realPlayerApi: RealPlayerApi,
)(implicit
    ec: scala.concurrent.ExecutionContext,
    system: akka.actor.ActorSystem,
) {

  import GameApiV2._

  private val keepAliveInterval = 70.seconds // play's idleTimeout = 75s

  def exportOne(game: Game, configInput: OneConfig): Fu[String] = {
    val config = configInput.copy(
      flags = configInput.flags
        .copy(
          evals = configInput.flags.evals && !game.playable,
          delayMoves = !configInput.noDelay,
        ),
    )
    game.notationImport ifTrue config.imported match {
      case Some(imported) if config.flags.csa == imported.isCsa => fuccess(imported.notation)
      case _ =>
        for {
          realPlayers <- config.playerFile
            .ifTrue(config.format == Format.NOTATION || config.flags.notationInJson)
            .??(realPlayerApi.apply)
          (game, analysis) <- enrich(config.flags)(game)
          bookmarked <- (config.format == Format.JSON) ?? bookmarkApi.exists(
            game,
            config.extras.bookmarksOf,
          )
          notationExport <- config.format match {
            case Format.JSON =>
              toJson(
                game,
                analysis,
                config.flags,
                realPlayers = realPlayers,
                extras = config.extras,
                bookmarked = bookmarked,
              ) dmap Json.stringify
            case Format.NOTATION =>
              notationDump(
                game,
                analysis,
                config.flags,
                realPlayers = realPlayers,
              ) dmap notationDump.toNotationString
          }
        } yield notationExport
    }
  }

  // file extension matching the content type set by the controllers
  // csa is only produced for standard games (lila.game.NotationDump)
  def fileType(configInput: Config, csaPossible: Boolean = true) = configInput.format match {
    case Format.NOTATION => if (configInput.flags.csa && csaPossible) "csa" else "kif"
    case Format.JSON =>
      configInput match {
        case _: OneConfig => "json"
        case _            => "ndjson"
      }
  }

  private val fileR = """[\s,]""".r
  def filename(game: Game, configInput: Config): Fu[String] =
    gameLightUsers(game) map { case (su, gu) =>
      java.net.URLEncoder.encode(
        fileR.replaceAllIn(
          "lishogi_game_%s_%s_vs_%s_%s.%s".format(
            Tag.UTCDate.format.format(java.time.Instant.ofEpochMilli(game.createdAt.getMillis)),
            notationDump.dumper.player(game.sentePlayer, su, lila.i18n.defaultLang),
            notationDump.dumper.player(game.gotePlayer, gu, lila.i18n.defaultLang),
            game.id,
            fileType(configInput, game.variant.standard),
          ),
          "_",
        ),
        "UTF-8",
      )
    }
  def filename(tour: Tournament, configInput: Config): String =
    java.net.URLEncoder.encode(
      fileR.replaceAllIn(
        "lishogi_tournament_%s_%s_%s.%s".format(
          Tag.UTCDate.format.format(java.time.Instant.ofEpochMilli(tour.startsAt.getMillis)),
          tour.id,
          lila.common.String.slugify(tour.name),
          fileType(configInput),
        ),
        "_",
      ),
      "UTF-8",
    )

  def exportByUser(config: ByUserConfig): Source[String, _] =
    Source futureSource {
      config.playerFile.??(realPlayerApi.apply) map { realPlayers =>
        gameRepo
          .sortedCursor(
            config.vs.fold(Query.user(config.user.id)) { Query.opponents(config.user, _) } ++
              Query.createdBetween(config.since, config.until) ++
              (!config.ongoing).??(Query.finished),
            Query.sortCreated,
            batchSize = config.perSecond.value,
          )
          .documentSource()
          .map(g => config.postFilter(g) option g)
          .throttle(config.perSecond.value * 10, 1 second, e => if (e.isDefined) 10 else 2)
          .mapConcat(_.toList)
          .take(config.max | Int.MaxValue)
          .via(preparationFlow(config, realPlayers))
          .keepAlive(keepAliveInterval, () => emptyMsgFor(config))
      }
    }

  // by date of the game, like the other exports, so that `until` pages the same way
  def exportBookmarks(config: ByUserConfig): Source[String, _] =
    bookmarkApi
      .gameIdsByUser(config.user, config.since)
      .grouped(500)
      .mapAsync(1) { bookmarks =>
        gameRepo.createdDates(bookmarks.map(_._1), config.since, config.until) dmap {
          _ -> bookmarks.last._2
        }
      }
      .concat(Source.single(Nil -> new DateTime(0)))
      .statefulMapConcat { () =>
        var waiting = List.empty[(Game.ID, DateTime)]

        // a game is older than its bookmark: none of the next ones is after `bookmarkedAt`
        { case (games, bookmarkedAt) =>
          val (ready, others) =
            (waiting ::: games).sortBy(-_._2.getMillis).span(!_._2.isBefore(bookmarkedAt))
          waiting = others
          ready.map(_._1)
        }
      }
      .take(config.max | Int.MaxValue)
      .grouped(config.perSecond.value)
      .throttle(1, 1 second)
      .mapAsync(1)(gameRepo.gamesFromSecondary)
      .mapConcat(identity)
      .via(preparationFlow(config, none))
      .keepAlive(keepAliveInterval, () => emptyMsgFor(config))

  def exportByIds(config: ByIdsConfig): Source[String, _] =
    Source futureSource {
      config.playerFile.??(realPlayerApi.apply) map { realPlayers =>
        gameRepo
          .sortedCursor(
            $inIds(config.ids),
            Query.sortCreated,
            batchSize = config.perSecond.value,
          )
          .documentSource()
          .throttle(config.perSecond.value, 1 second)
          .via(preparationFlow(config, realPlayers))
      }
    }

  def exportByTournament(config: ByTournamentConfig): Source[String, _] =
    Source futureSource {
      tournamentRepo
        .byId(config.tournamentId)
        .flatMap[
          Source[(Game, Option[shogi.Color.Map[String]]), _],
        ] {
          case Some(tour) if tour.hasArrangements =>
            // robin and organized games are recorded on arrangements, not pairings
            arrangementRepo.gameIdsByTour(tour.id) map { gameIds =>
              gameRepo
                .sortedCursor(
                  $inIds(gameIds),
                  Query.sortCreated,
                  batchSize = config.perSecond.value,
                )
                .documentSource()
                .throttle(config.perSecond.value, 1 second)
                .map(game => (game, none[shogi.Color.Map[String]]))
            }
          case tour =>
            val isTeamBattle = tour.exists(_.isTeamBattle)
            fuccess {
              pairingRepo
                .sortedCursor(
                  tournamentId = config.tournamentId,
                  batchSize = config.perSecond.value,
                )
                .documentSource()
                .grouped(config.perSecond.value)
                .throttle(1, 1 second)
                .mapAsync(1) { pairings =>
                  isTeamBattle.?? {
                    playerRepo
                      .teamsOfPlayers(config.tournamentId, pairings.flatMap(_.users).distinct)
                      .dmap(_.toMap)
                  } flatMap { playerTeams =>
                    gameRepo.gameOptionsFromSecondary(pairings.map(_.gameId)) map {
                      _.zip(pairings) collect { case (Some(game), pairing) =>
                        import cats.implicits._
                        (
                          game,
                          (
                            playerTeams.get(pairing.user1),
                            playerTeams.get(
                              pairing.user2,
                            ),
                          ) mapN shogi.Color.Map.apply[String],
                        )
                      }
                    }
                  }
                }
                .mapConcat(identity)
            }
        } map {
        _.mapAsync(4) { case (game, teams) =>
          enrich(config.flags)(game) dmap { (_, teams) }
        }
          .mapAsync(4) { case ((game, analysis), teams) =>
            config.format match {
              case Format.NOTATION =>
                notationDump.formatter(config.flags)(game, analysis, teams, none)
              case Format.JSON =>
                def addBerserk(color: shogi.Color)(json: JsObject) =
                  if (game.player(color).berserk)
                    json deepMerge Json.obj(
                      "players" -> Json.obj(color.name -> Json.obj("berserk" -> true)),
                    )
                  else json
                toJson(game, analysis, config.flags, teams) dmap
                  addBerserk(shogi.Sente) dmap
                  addBerserk(shogi.Gote) dmap { json =>
                    s"${Json.stringify(json)}\n"
                  }
            }
          }
      }
    }

  private def preparationFlow(config: Config, realPlayers: Option[RealPlayers]) =
    withBookmarks(config)
      .mapAsync(4) { case (game, bookmarked) =>
        enrich(config.flags)(game) dmap { case (game, analysis) => (game, analysis, bookmarked) }
      }
      .mapAsync(4) { case (game, analysis, bookmarked) =>
        config.format match {
          case Format.NOTATION =>
            notationDump.formatter(config.flags)(game, analysis, None, realPlayers)
          case Format.JSON =>
            toJson(
              game,
              analysis,
              config.flags,
              None,
              realPlayers,
              config.extras,
              bookmarked,
            ) dmap { json =>
              s"${Json.stringify(json)}\n"
            }
        }
      }

  private def withBookmarks(config: Config): Flow[Game, (Game, Boolean), _] =
    config.extras.bookmarksOf.ifTrue(config.format == Format.JSON) match {
      case None => Flow[Game].map(_ -> false)
      case user =>
        Flow[Game]
          .groupedWithin(20, 300.millis)
          .mapAsync(1) { games =>
            bookmarkApi.filterGameIdsBookmarkedBy(games, user) dmap { ids =>
              games.map(g => g -> ids(g.id))
            }
          }
          .mapConcat(identity)
    }

  private def enrich(flags: WithFlags)(game: Game) =
    (flags.evals ?? analysisRepo.byGame(game)) dmap {
      (game, _)
    }

  private def emptyMsgFor(config: Config) =
    config.format match {
      case Format.NOTATION => "\n"
      case Format.JSON     => "{}\n"
    }

  // games with their last position, for the lists of the mobile app
  def recentLightGames(user: User, nb: Int, bookmarksOf: Option[User]): Fu[List[JsObject]] =
    gameRepo
      .sortedCursor(Query.user(user.id) ++ Query.finished, Query.sortCreated)
      .gather[List](nb) flatMap { lightGames(_, bookmarksOf) }

  def lightGames(games: Seq[Game], bookmarksOf: Option[User]): Fu[List[JsObject]] =
    bookmarkApi.filterGameIdsBookmarkedBy(games, bookmarksOf) flatMap { bookmarked =>
      games.toList.map { g =>
        toJson(
          g,
          none,
          WithFlags(moves = false, evals = false, delayMoves = true),
          extras = JsonExtras(lastSfen = true),
          bookmarked = bookmarked(g.id),
        )
      }.sequenceFu
    }

  private[api] def toJson(
      g: Game,
      analysisOption: Option[Analysis],
      withFlags: WithFlags,
      teams: Option[GameTeams] = None,
      realPlayers: Option[RealPlayers] = None,
      extras: JsonExtras = JsonExtras(),
      bookmarked: Boolean = false,
  ): Fu[JsObject] =
    for {
      lightUsers <- gameLightUsers(g) dmap { case (wu, bu) => List(wu, bu) }
      notation <-
        withFlags.notationInJson ?? notationDump
          .apply(g, analysisOption, withFlags, realPlayers = realPlayers)
          .dmap(notationDump.toNotationString)
          .dmap(some)
      flags = withFlags keepDelayIf g.playable
      usis  = flags applyDelay g.usis
    } yield Json
      .obj(
        "id"         -> g.id,
        "rated"      -> g.rated,
        "variant"    -> g.variant.key,
        "perf"       -> g.perfKey,
        "createdAt"  -> g.createdAt,
        "lastMoveAt" -> g.movedAt,
        "status"     -> g.status.name,
        "players" -> JsObject(g.players zip lightUsers map { case (p, user) =>
          p.color.name -> Json
            .obj()
            .add("user", user)
            .add("rating", p.rating)
            .add("ratingDiff", p.ratingDiff)
            .add("name", p.name)
            .add("provisional" -> p.provisional)
            .add("aiLevel" -> p.aiLevel)
            .add("analysis" -> analysisOption.flatMap(analysisJson.player(g pov p.color)))
            .add("team" -> teams.map(_(p.color)))
        }),
      )
      .add("source" -> g.source)
      .add("initialSfen" -> g.initialSfen)
      .add("winner" -> g.winnerColor.map(_.name))
      .add("moves" -> withFlags.moves.option(usis.map(_.usi) mkString " "))
      .add("clocks" -> extras.clocks.??(g.bothClockStates).map(_.take(usis.size).map(_.centis)))
      .add("lastSfen" -> extras.lastSfen.option(sfenAfter(g, usis).value))
      .add("lastMove" -> extras.lastSfen.??(usis.lastOption).map(_.usi))
      .add("bookmarked" -> bookmarked)
      .add("notation" -> notation)
      .add("daysPerTurn" -> g.daysPerTurn)
      .add(
        "analysis" -> analysisOption
          .ifTrue(withFlags.evals)
          .map(analysisJson.moves(_, withGlyph = false)),
      )
      .add("tournament" -> g.tournamentId)
      .add("clock" -> g.clock.map { clock =>
        Json.obj(
          "initial"   -> clock.limitSeconds,
          "increment" -> clock.incrementSeconds,
          "byoyomi"   -> clock.byoyomiSeconds,
          "periods"   -> clock.periodsTotal,
          "totalTime" -> clock.estimateTotalSeconds,
        )
      })

  private def sfenAfter(g: Game, usis: Seq[Usi]): Sfen =
    if (usis.sizeIs == g.usis.size) g.position.toSfen
    else
      Replay.positionsWhileValid(usis, g.initialSfen, g.variant) match {
        case (positions, _) => positions.lastOption.fold(g.variant.initialSfen)(_.toSfen)
      }

  private def gameLightUsers(game: Game): Fu[(Option[LightUser], Option[LightUser])] =
    (game.sentePlayer.userId ?? getLightUser) zip (game.gotePlayer.userId ?? getLightUser)
}

object GameApiV2 {

  sealed trait Format
  object Format {
    case object NOTATION extends Format
    case object JSON     extends Format
    def byRequest(req: play.api.mvc.RequestHeader) =
      if (HTTPRequest acceptsNdJson req) JSON else NOTATION
  }

  // given in json only, and only when asked for
  case class JsonExtras(
      clocks: Boolean = false,
      lastSfen: Boolean = false,
      bookmarksOf: Option[User] = None,
  )

  sealed trait Config {
    val format: Format
    val flags: WithFlags
    val extras: JsonExtras = JsonExtras()
  }

  case class OneConfig(
      format: Format,
      imported: Boolean,
      flags: WithFlags,
      noDelay: Boolean,
      playerFile: Option[String],
      override val extras: JsonExtras = JsonExtras(),
  ) extends Config

  case class ByUserConfig(
      user: User,
      vs: Option[User],
      format: Format,
      since: Option[DateTime] = None,
      until: Option[DateTime] = None,
      max: Option[Int] = None,
      rated: Option[Boolean] = None,
      perfType: Set[lila.rating.PerfType],
      analysed: Option[Boolean] = None,
      ongoing: Boolean = false,
      color: Option[shogi.Color],
      flags: WithFlags,
      perSecond: MaxPerSecond,
      playerFile: Option[String],
      override val extras: JsonExtras = JsonExtras(),
  ) extends Config {
    def postFilter(g: Game) =
      rated.fold(true)(g.rated ==) && {
        perfType.isEmpty || perfType.contains(g.perfType)
      } && color.fold(true) { c =>
        g.player(c).userId has user.id
      } && analysed.fold(true)(g.metadata.analysed ==)
  }

  case class ByIdsConfig(
      ids: Seq[Game.ID],
      format: Format,
      flags: WithFlags,
      perSecond: MaxPerSecond,
      playerFile: Option[String] = None,
      override val extras: JsonExtras = JsonExtras(),
  ) extends Config

  case class ByTournamentConfig(
      tournamentId: Tournament.ID,
      format: Format,
      flags: WithFlags,
      perSecond: MaxPerSecond,
  ) extends Config

}
