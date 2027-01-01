package lila.pref

import scala.concurrent.duration._

import reactivemongo.api.ReadPreference
import reactivemongo.api.bson._

import lila.common.LilaTime
import lila.db.dsl._
import lila.user.User
import lila.user.UserRepo

// Only percentages are kept, never user counts
case class PrefStats(charts: Map[String, List[PrefStats.Share]]) {

  def apply(chart: PrefStats.Chart): List[PrefStats.Share] = ~charts.get(chart.key)

  def isEmpty = charts.forall(_._2.isEmpty)
}

object PrefStats {

  case class Share(value: String, percent: Double)

  val minPercent   = 1d
  val activeMonths = 6

  /** @param key
    *   also the db field
    * @param default
    *   what users without a saved value get, none if they should be left out
    * @param normalize
    *   maps a db value to the value actually used by the site
    */
  sealed abstract class Chart(
      val key: String,
      val default: Option[String],
      val normalize: String => String,
  )

  sealed abstract class PrefChart(key: String, default: String, isValid: String => Boolean)
      extends Chart(key, default.some, v => if (isValid(v)) v else default)

  sealed abstract class IntChart(key: String, default: Int, choices: Seq[Int])
      extends PrefChart(key, default.toString, choices.map(_.toString).contains)

  private def d = Pref.default

  case object BoardTheme extends PrefChart("theme", d.theme, Theme.contains)
  case object Pieces     extends PrefChart("pieceSet", d.pieceSet, PieceSet.contains)
  case object ChuPieces  extends PrefChart("chuPieceSet", d.chuPieceSet, ChuPieceSet.contains)
  case object KyoPieces  extends PrefChart("kyoPieceSet", d.kyoPieceSet, KyoPieceSet.contains)
  case object Sound      extends PrefChart("soundSet", d.soundSet, SoundSet.contains)
  case object ClockSound extends PrefChart("clockSoundSet", d.clockSoundSet, ClockSoundSet.contains)
  case object BgTheme    extends PrefChart("bg", d.background, Background.contains)
  case object MoveNotation extends IntChart("notation", d.notation, Notations.all.map(_.index))
  case object Coords       extends IntChart("coords", d.coords, Pref.Coords.choices)
  case object MoveEvent    extends IntChart("moveEvent", d.moveEvent, Pref.MoveEvent.choices)
  case object ColorName    extends IntChart("colorName", d.colorName, Pref.ColorName.choices)

  // users without a known language are left out, British and American English are counted together
  case object Language
      extends Chart(
        User.BSONFields.lang,
        none,
        code => if (code.startsWith("en-")) "en" else code,
      )

  val allCharts: List[Chart] = List(
    Language,
    BoardTheme,
    Pieces,
    ChuPieces,
    KyoPieces,
    Sound,
    ClockSound,
    BgTheme,
    MoveNotation,
    Coords,
    MoveEvent,
    ColorName,
  )

  def toShares(chart: Chart, counts: List[(Option[String], Int)]): List[Share] = {
    val byValue = counts
      .flatMap { case (value, nb) => value.map(chart.normalize).orElse(chart.default).map(_ -> nb) }
      .groupMapReduce(_._1)(_._2)(_ + _)
    val total = byValue.values.sum
    byValue.toList
      .map { case (value, nb) => Share(value, nb * 100d / total) }
      .filter(_.percent >= minPercent)
      .sortBy(s => (-s.percent, s.value))
      .map(s => s.copy(percent = Math.round(s.percent * 10) / 10d))
  }
}

final class PrefStatsApi(
    prefColl: Coll,
    userRepo: UserRepo,
    mongoCache: lila.memo.MongoCache.Api,
)(implicit ec: scala.concurrent.ExecutionContext) {

  import PrefStats._

  implicit private val shareHandler: BSONDocumentHandler[Share]     = Macros.handler[Share]
  implicit private val statsHandler: BSONDocumentHandler[PrefStats] = Macros.handler[PrefStats]

  private val cache = mongoCache.unit[PrefStats](
    "pref:stats",
    719 minutes,
  ) { loader =>
    _.refreshAfterWrite(12 hours)
      .buildAsyncFuture(loader(_ => compute))
  }

  def get: Fu[PrefStats] = cache.get {}

  private def compute: Fu[PrefStats] =
    userRepo.coll
      .aggregateOne(
        readPreference = ReadPreference.secondaryPreferred,
        allowDiskUse = true,
      ) { framework =>
        import framework._
        Match(
          userRepo.enabledNoBotSelect ++
            $doc(User.BSONFields.seenAt $gt LilaTime.minusMonths(nowInstant, activeMonths)),
        ) -> List(
          Project($doc(Language.key -> true)),
          PipelineOperator(
            $doc(
              "$lookup" -> $doc(
                "from"         -> prefColl.name,
                "localField"   -> "_id",
                "foreignField" -> "_id",
                "as"           -> "pref",
              ),
            ),
          ),
          PipelineOperator(
            $doc(
              "$facet" -> $doc(allCharts.map { chart =>
                // $lookup gives an array of at most one pref
                val value: BSONValue =
                  if (chart == Language) BSONString(s"$$${chart.key}")
                  else $doc("$arrayElemAt" -> $arr(s"$$pref.${chart.key}", 0))
                chart.key -> $arr($doc("$sortByCount" -> $doc("$toString" -> value)))
              }),
            ),
          ),
        )
      }
      .map { docOpt =>
        PrefStats(
          allCharts.map { chart =>
            val counts = for {
              doc   <- docOpt.toList
              group <- ~doc.getAsOpt[List[Bdoc]](chart.key)
              nb    <- group.int("count")
            } yield group.string("_id") -> nb
            chart.key -> toShares(chart, counts)
          }.toMap,
        )
      }
}
