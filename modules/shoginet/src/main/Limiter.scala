package lila.shoginet

import scala.concurrent.duration._

import reactivemongo.api.bson._

import lila.common.IpAddress
import lila.db.dsl._

final private class Limiter(
    analysisColl: Coll,
    requesterApi: lila.analyse.RequesterApi,
)(implicit ec: scala.concurrent.ExecutionContext) {

  def apply(sender: Work.Sender, ignoreConcurrentCheck: Boolean): Fu[Boolean] =
    (if (ignoreConcurrentCheck) queuedStudyCheck(sender) else concurrentCheck(sender)) flatMap {
      case false => fuFalse
      case true  => perDayCheck(sender)
    }

  private val RequestLimitPerIP = new lila.memo.RateLimit[IpAddress](
    credits = 50,
    duration = 20 hours,
    key = "request_analysis.ip",
  )

  private def concurrentCheck(sender: Work.Sender) =
    sender match {
      case Work.Sender(_, _, _, mod, system) if mod || system => fuTrue
      case Work.Sender(Some(userId), _, _, _, _) =>
        !analysisColl.exists(
          $doc(
            "sender.userId" -> userId,
          ),
        )
      case Work.Sender(_, _, Some(ip), _, _) =>
        !analysisColl.exists(
          $doc(
            "sender.ip" -> ip,
          ),
        )
      case _ => fuFalse
    }

  private val maxQueuedStudyWorks = 5

  private def queuedStudyCheck(sender: Work.Sender) =
    sender match {
      case Work.Sender(_, _, _, mod, system) if mod || system => fuTrue
      case Work.Sender(Some(userId), _, _, _, _) =>
        analysisColl.countSel(
          $doc(
            "sender.userId" -> userId,
            $or("game.studyId" $exists true, "sender.postGameStudy" $exists true),
          ),
        ) map (_ < maxQueuedStudyWorks)
      case _ => fuTrue
    }

  private val maxPerDay = 30

  private def perDayCheck(sender: Work.Sender) =
    sender match {
      case Work.Sender(_, _, _, mod, system) if mod || system => fuTrue
      case Work.Sender(Some(userId), _, _, _, _) =>
        requesterApi.tryAdd(userId, maxPerDay)
      case Work.Sender(_, _, Some(ip), _, _) =>
        fuccess {
          RequestLimitPerIP(ip, cost = 1)(true)(false)
        }
      case _ => fuFalse
    }
}
