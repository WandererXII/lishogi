package lila.evaluation

import org.joda.time.DateTime
import org.specs2.mutable._
import reactivemongo.api.bson._

import lila.db.dsl._

class AggregateAssessmentTest extends Specification {

  val noFlags = PlayerFlags(
    suspiciousErrorRate = false,
    alwaysHasAdvantage = false,
    highBlurRate = false,
    moderateBlurRate = false,
    highlyConsistentMoveTimes = false,
    moderatelyConsistentMoveTimes = false,
    noFastMoves = false,
  )

  def pa(id: String, a: GameAssessment, sfAvg: Int, tc: Double, hcmt: Boolean = false) =
    PlayerAssessment(
      _id = s"$id/sente",
      gameId = id,
      userId = "u",
      sente = true,
      assessment = a,
      date = DateTime.now,
      flags = noFlags.copy(highlyConsistentMoveTimes = hcmt),
      sfAvg = sfAvg,
      sfSd = 0,
      mtAvg = 100,
      mtSd = 10,
      blurs = 0,
      blurStreak = None,
      mtStreak = None,
      tcFactor = Some(tc),
    )

  // user is not read by the tested members
  def agg(pas: List[PlayerAssessment]) = PlayerAggregateAssessment(null, pas)

  "sfAvgGiven" should {
    "use sd / sqrt(n)" in {
      // values 10, 30: mean 20, sample sd = 14.142, width = 1.96 * 14.142 / sqrt(2) = 19.6
      val a = agg(
        List(
          pa("g1", GameAssessment.NotCheating, 10, 1),
          pa("g2", GameAssessment.NotCheating, 30, 1),
        ),
      )
      a.sfAvgGiven(_ => true) must_== Some((20, 0, 39))
    }
  }

  "reportText" should {
    "round weighted sums and not indent" in {
      val a = agg(
        List(
          pa("g1", GameAssessment.Cheating, 10, 0.6),
          pa("g2", GameAssessment.Cheating, 10, 0.6),
          pa("g3", GameAssessment.Cheating, 10, 0.6),
          pa("g4", GameAssessment.LikelyCheating, 10, 0.6, hcmt = true),
        ),
      )
      val lines = a.reportText(3).split("\n").toList
      lines.take(2) must_== List(
        "Cheating Games: 3 (weighted: 1.8)",
        "Likely Cheating Games: 1 (weighted: 0.9)",
      )
      lines.size must_== 5
      lines.forall(l => !l.startsWith(" ")) must beTrue
    }
    "print whole numbers without decimals" in {
      agg(Nil).reportText(
        3,
      ) must_== "Cheating Games: 0 (weighted: 0)\nLikely Cheating Games: 0 (weighted: 0)"
    }
  }

  "old documents with hold fields" should {
    "still decode" in {
      import PlayerFlags.playerFlagsBSONHandler
      val handler = Macros.handler[PlayerAssessment]
      val flags   = $doc("ser" -> true, "nfm" -> true, "sha" -> true)
      playerFlagsBSONHandler.readTry(flags).get must_== noFlags.copy(
        suspiciousErrorRate = true,
        noFastMoves = true,
      )
      val doc = $doc(
        "_id"        -> "g1/sente",
        "gameId"     -> "g1",
        "userId"     -> "u",
        "sente"      -> true,
        "assessment" -> 4,
        "date"       -> DateTime.now,
        "flags"      -> flags,
        "sfAvg"      -> 10,
        "sfSd"       -> 1,
        "mtAvg"      -> 100,
        "mtSd"       -> 10,
        "blurs"      -> 0,
        "hold"       -> true,
        "tcFactor"   -> 1.0,
      )
      val read = handler.readTry(doc).get
      read.assessment must_== GameAssessment.LikelyCheating
      read.flags.suspiciousErrorRate must beTrue
      read.tcFactor must_== Some(1.0)
    }
  }
}
