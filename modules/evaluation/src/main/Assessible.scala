package lila.evaluation

import org.joda.time.DateTime

import shogi.Color

import lila.analyse.Accuracy
import lila.analyse.Analysis
import lila.game.Game
import lila.game.Pov

case class Analysed(game: Game, analysis: Analysis)

case class Assessible(analysed: Analysed, color: Color) {
  import Statistics._
  import analysed._

  lazy val suspiciousErrorRate: Boolean =
    listAverage(Accuracy.diffsList(Pov(game, color), analysis)) < (if (game.isVeryFast) 60
                                                                   else if (game.isFast) 50
                                                                   else 40)

  lazy val alwaysHasAdvantage: Boolean =
    !analysis.infos.exists { info =>
      info.cp.fold(info.mate.fold(false) { a =>
        (a.signum == color.fold(-1, 1))
      }) { cp =>
        color.fold(cp.centipawns < -200, cp.centipawns > 200)
      }
    }

  lazy val highBlurRate: Boolean =
    !game.isSimul && game.playerBlurPercent(color) > 90

  lazy val moderateBlurRate: Boolean =
    !game.isSimul && game.playerBlurPercent(color) > 70

  lazy val highestChunkBlurs: Int =
    game.player(color).blurs.booleans.sliding(12).map(_.count(identity)).max

  lazy val highChunkBlurRate: Boolean =
    highestChunkBlurs >= 11

  lazy val moderateChunkBlurRate: Boolean =
    highestChunkBlurs >= 8

  lazy val highlyConsistentMoveTimes: Boolean =
    if (game.clock.forall(_.estimateTotalSeconds > 60))
      moveTimeCoefVariation(Pov(game, color)) ?? { cvIndicatesHighlyFlatTimes(_) }
    else
      false

  // moderatelyConsistentMoveTimes must stay in Statistics because it's used in classes that do not use Assessible

  lazy val highlyConsistentMoveTimeStreaks: Boolean =
    if (game.clock.forall(_.estimateTotalSeconds > 60))
      slidingMoveTimesCvs(Pov(game, color)) ?? {
        _ exists cvIndicatesHighlyFlatTimesForStreaks
      }
    else
      false

  lazy val mkFlags: PlayerFlags = PlayerFlags(
    suspiciousErrorRate,
    alwaysHasAdvantage,
    highBlurRate || highChunkBlurRate,
    moderateBlurRate || moderateChunkBlurRate,
    highlyConsistentMoveTimes || highlyConsistentMoveTimeStreaks,
    moderatelyConsistentMoveTimes(Pov(game, color)),
    noFastMoves(Pov(game, color)),
  )

  private val T = true
  private val F = false

  private def rankCheating: GameAssessment = {
    import GameAssessment._
    val flags = mkFlags
    val assessment = flags match {
      //               SF1 SF2 BLR1 BLR2 HCMT MCMT NFM
      case PlayerFlags(T, _, T, _, _, _, T) =>
        Cheating // high accuracy, high blurs, no fast moves
      case PlayerFlags(T, _, _, T, _, _, _) => Cheating // high accuracy, moderate blurs
      case PlayerFlags(T, _, _, _, T, _, _) =>
        Cheating // high accuracy, highly consistent move times
      case PlayerFlags(_, _, T, _, T, _, _) =>
        Cheating // high blurs, highly consistent move times

      case PlayerFlags(_, _, _, T, _, T, _) =>
        LikelyCheating // moderate blurs, consistent move times
      case PlayerFlags(_, _, _, _, T, _, _) => LikelyCheating // very consistent move times
      case PlayerFlags(_, T, T, _, _, _, _) => LikelyCheating // always has advantage, high blurs

      case PlayerFlags(_, T, _, _, _, T, T) =>
        Unclear // always has advantage, consistent move times
      case PlayerFlags(T, _, _, _, _, T, T) =>
        Unclear // high accuracy, consistent move times, no fast moves
      case PlayerFlags(T, _, _, F, _, F, T) =>
        Unclear // high accuracy, no fast moves, but doesn't blur or flat line

      case PlayerFlags(T, _, _, _, _, _, F) =>
        UnlikelyCheating // high accuracy, but has fast moves

      case PlayerFlags(F, F, _, _, _, _, _) =>
        NotCheating // low accuracy, doesn't hold advantage
      case _ => NotCheating
    }

    if (~game.wonBy(color)) assessment
    else if (assessment == Cheating) LikelyCheating
    else if (assessment == LikelyCheating) Unclear
    else assessment
  }

  lazy val sfAvg: Int = listAverage(Accuracy.diffsList(Pov(game, color), analysis)).toInt
  lazy val sfSd: Int  = listDeviation(Accuracy.diffsList(Pov(game, color), analysis)).toInt
  lazy val mtAvg: Int = listAverage(~game.moveTimesBeforeByoyomi(color) map (_.roundTenths)).toInt
  lazy val mtSd: Int  = listDeviation(~game.moveTimesBeforeByoyomi(color) map (_.roundTenths)).toInt
  lazy val blurs: Int = game.playerBlurPercent(color)

  lazy val tcFactor: Double =
    if (game.isVeryFast || game.isFast) 1.25
    else if (game.isSlow) 1.0
    else if (game.isVerySlow) 0.6
    else 1.0

  def playerAssessment: PlayerAssessment =
    PlayerAssessment(
      _id = game.id + "/" + color.name,
      gameId = game.id,
      userId = ~game.player(color).userId,
      sente = (color == Color.Sente),
      assessment = rankCheating,
      date = DateTime.now,
      // meta
      flags = mkFlags,
      sfAvg = sfAvg,
      sfSd = sfSd,
      mtAvg = mtAvg,
      mtSd = mtSd,
      blurs = blurs,
      blurStreak = highestChunkBlurs.some.filter(0 <),
      mtStreak = highlyConsistentMoveTimeStreaks.some.filter(identity),
      tcFactor = tcFactor.some,
    )
}
