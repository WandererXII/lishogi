package lila.plan

import scala.concurrent.duration._

import reactivemongo.api._

import lila.common.Bus
import lila.common.LilaTime
import lila.common.config.Secret
import lila.db.dsl._
import lila.memo.CacheApi._
import lila.user.User
import lila.user.UserRepo

final class PlanApi(
    patronColl: Coll,
    chargeColl: Coll,
    notifier: PlanNotifier,
    userRepo: UserRepo,
    lightUserApi: lila.user.LightUserApi,
    cacheApi: lila.memo.CacheApi,
    mongoCache: lila.memo.MongoCache.Api,
    payPalIpnKey: Secret,
    monthlyGoalApi: MonthlyGoalApi,
)(implicit ec: scala.concurrent.ExecutionContext) {

  import BsonHandlers._
  import ChargeHandlers._
  import PatronHandlers._

  def onPaypalCharge(
      userId: Option[User.ID],
      email: Option[Patron.PayPal.Email],
      subId: Option[Patron.PayPal.SubId],
      cents: Cents,
      currency: Option[String],
      paymentStatus: Option[String],
      name: Option[String],
      txnId: Option[String],
      ip: String,
      key: String,
  ): Funit =
    if (key != payPalIpnKey.value) {
      logger.error(s"Invalid PayPal IPN key $key from $ip $userId $cents")
      funit
    } else if (!currency.contains("USD")) {
      logger.warn(
        s"Ignoring non-USD paypal charge from $ip $userId gross ${BigDecimal(cents.value) / 100} $currency $txnId",
      )
      funit
    } else if (paymentStatus.exists(_ != "Completed")) {
      logger.info(
        s"Ignoring paypal charge with status $paymentStatus from $ip $userId $cents $txnId",
      )
      funit
    } else if (cents.value < 100) {
      logger.info(s"Ignoring small paypal charge from $ip $userId $cents $txnId")
      funit
    } else {
      val charge = Charge.make(
        userId = userId,
        payPal = Charge
          .PayPal(
            name = name,
            email = email.map(_.value),
            txnId = txnId,
            subId = subId.map(_.value),
            ip = ip.some,
          )
          .some,
        cents = cents,
      )
      // PayPal resends the same transaction (retries after an error): store it only once,
      // but still apply the plan update, which may be what failed the first time
      txnId.??(id => chargeColl.exists($doc("payPal.txnId" -> id))).flatMap { recorded =>
        if (recorded) fuccess(logger.info(s"Paypal charge $txnId of $userId already recorded"))
        else addCharge(charge)
      } >>
        (userId ?? userRepo.named) flatMap {
          _ ?? { applyPaypalCharge(_, charge) }
        }
    }

  // A payment we got no usable IPN for, or that was made while logged off (recorded without user).
  // Without txnId we can't tell if it is already recorded, so it is always added.
  def addMissedPaypalCharge(user: User, cents: Cents, txnId: Option[String]): Funit =
    txnId.??(id => chargeColl.one[Charge]($doc("payPal.txnId" -> id))) flatMap {
      case Some(charge) if charge.userId.exists(_ != user.id) =>
        fufail(s"Transaction ${~txnId} is already recorded for ${~charge.userId}")
      case Some(charge) if charge.cents != cents =>
        fufail(s"Transaction ${~txnId} is already recorded with amount ${charge.cents}")
      case Some(charge) =>
        charge.userId.isEmpty ?? {
          chargeColl.updateField($id(charge.id), "userId", user.id).void
        } inject charge
      case None =>
        val charge = Charge.make(
          userId = user.id.some,
          payPal = Charge
            .PayPal(ip = none, name = none, email = none, txnId = txnId, subId = none)
            .some,
          cents = cents,
        )
        addCharge(charge) inject charge
    } flatMap { applyPaypalCharge(user, _) }

  private def applyPaypalCharge(user: User, charge: Charge): Funit = {
    val subId = charge.payPal.flatMap(_.subId) map Patron.PayPal.SubId.apply
    val payPal = Patron.PayPal(
      email = charge.payPal.flatMap(_.email) map Patron.PayPal.Email.apply,
      subId = subId,
      lastCharge = nowInstant,
    )
    userPatron(user).flatMap {
      case None =>
        patronColl.insert.one(
          Patron(
            _id = Patron.UserId(user.id),
            payPal = payPal.some,
          ).expireInOneMonth,
        ) >>
          setDbUserPlanOnDonation(user, lila.user.Plan.start) >>
          notifier.onStart(user)
      case Some(patron) =>
        // a one-time donation doesn't end the running subscription
        val runningSub = patron.payPal.filter(_.renew && subId.isEmpty)
        val p2 = patron
          .copy(
            payPal = runningSub.fold(payPal)(_.copy(lastCharge = payPal.lastCharge)).some,
            free = none,
          )
          .expireInOneMonth
        // a returning patron (plan inactive) is announced like a new one; renewals
        // and PayPal retries find the plan already active and are not
        patronColl.update.one($id(patron.id), p2) >>
          setDbUserPlanOnDonation(user, user.plan.enable) >>
          (!user.plan.active ?? notifier.onStart(user))
    } >> {
      charge.lifetimeWorthy ?? setLifetime(user)
    } >>- logger.info(s"Charged ${user.username} with paypal: ${charge.cents}")
  }

  private def setDbUserPlanOnDonation(user: User, plan: lila.user.Plan): Funit =
    setDbUserPlan(user, plan) >>- {
      Bus.publish(lila.hub.actorApi.plan.PlanDonation(user.id, plan.months), "plan")
    }

  import PlanApi.SyncResult.ReloadUser
  import PlanApi.SyncResult.Synced

  def sync(user: User): Fu[PlanApi.SyncResult] =
    userPatron(user) flatMap {

      case None if user.plan.active =>
        logger.warn(s"${user.username} sync: disable plan of non-patron")
        setDbUserPlan(user, user.plan.disable) inject ReloadUser

      case None => fuccess(Synced(none))

      case Some(patron) =>
        patron.payPal match {

          case Some(_) =>
            if (!user.plan.active) {
              logger.warn(s"${user.username} sync: enable plan of customer with paypal")
              setDbUserPlan(user, user.plan.enable) inject ReloadUser
            } else fuccess(Synced(patron.some))

          case None if patron.isLifetime => fuccess(Synced(patron.some))

          case None if patron.isPatreon => fuccess(Synced(patron.some))

          // a cancelled Patreon patron keeps the plan until expiresAt, when Expiration ends it
          case None
              if user.plan.active && patron.free.isEmpty && !patron.expiresAt.exists(
                _.isAfterNow,
              ) =>
            logger.warn(s"${user.username} sync: disable plan of patron with no paypal")
            setDbUserPlan(user, user.plan.disable) inject ReloadUser

          case _ => fuccess(Synced(patron.some))
        }
    }

  // subscr_cancel: the subscription won't renew. Forget its id so a new monthly subscription
  // can be started; the paid period still ends through Expiration.
  def onPaypalSubscriptionCancel(
      userId: Option[User.ID],
      subId: Option[Patron.PayPal.SubId],
      ip: String,
      key: String,
  ): Funit =
    if (key != payPalIpnKey.value) {
      logger.error(s"Invalid PayPal IPN key $key from $ip $userId subscr_cancel")
      funit
    } else
      (userId, subId) match {
        case (Some(uid), Some(sid)) =>
          patronColl.update
            .one($id(uid) ++ $doc("payPal.subId" -> sid.value), $unset("payPal.subId"))
            .map { res =>
              if (res.n > 0) logger.info(s"Paypal subscription ${sid.value} of $uid cancelled")
              else
                logger.info(
                  s"Ignoring paypal subscr_cancel ${sid.value} of $uid: no matching subscription",
                )
            }
        case _ =>
          fuccess(
            logger.info(s"Ignoring paypal subscr_cancel without user or subscription from $ip"),
          )
      }

  def isLifetime(user: User): Fu[Boolean] =
    userPatron(user) map {
      _.exists(_.isLifetime)
    }

  def isPatreon(user: User): Fu[Boolean] =
    userPatron(user) map {
      _.exists(_.isPatreon)
    }

  def unsetPatreon(user: User): Funit =
    userPatron(user) flatMap { patronOpt =>
      val patron = patronOpt
        .getOrElse(Patron(_id = Patron.UserId(user.id)))
        .copy(
          patreon = false.some,
        )
        .expireInOneMonth
      patronColl.update
        .one(
          $id(user.id),
          patron,
        )
        .void >>- lightUserApi.invalidate(user.id)
    }

  def setPatreon(user: User, cents: Cents): Funit = {
    val charge = Charge.make(
      userId = Some(user.id),
      cents = cents,
    )
    addCharge(charge) >>
      setDbUserPlanOnDonation(user, user.plan.enable) >> patronColl.update
        .one(
          $id(user.id),
          $set(
            "patreon"   -> true,
            "expiresAt" -> LilaTime.plusMonths(nowInstant, 1).plusDays(1),
          ),
          upsert = true,
        )
        .void >>- lightUserApi.invalidate(user.id)
  }

  def setLifetime(user: User): Funit =
    userRepo.setPlan(
      user,
      user.plan.enable,
    ) >> patronColl.update
      .one(
        $id(user.id),
        $set(
          "lifetime" -> true,
          "free"     -> Patron.Free(nowInstant),
        ),
        upsert = true,
      )
      .void >>- lightUserApi.invalidate(user.id)

  def giveMonth(user: User): Funit =
    userRepo.setPlan(
      user,
      user.plan.enable,
    ) >> patronColl.update
      .one(
        $id(user.id),
        $set(
          "free"      -> Patron.Free(nowInstant),
          "expiresAt" -> LilaTime.plusMonths(nowInstant, 1).plusDays(1),
        ),
        upsert = true,
      )
      .void >>- lightUserApi.invalidate(user.id)

  private val recentChargeUserIdsNb = 100
  private val recentChargeUserIdsCache = cacheApi.unit[List[User.ID]] {
    _.refreshAfterWrite(30 minutes)
      .buildAsyncFuture { _ =>
        chargeColl.primitive[User.ID](
          $empty,
          sort = $doc("date" -> -1),
          nb = recentChargeUserIdsNb * 3 / 2,
          "userId",
        ) flatMap filterUserIds dmap (_ take recentChargeUserIdsNb)
      }
  }

  def recentChargeUserIds: Fu[List[User.ID]] = recentChargeUserIdsCache.getUnit

  def recentChargesOf(user: User): Fu[List[Charge]] =
    chargeColl.find($doc("userId" -> user.id)).sort($doc("date" -> -1)).cursor[Charge]().list()

  private val topPatronUserIdsNb = 300
  private val topPatronUserIdsCache = mongoCache.unit[List[User.ID]](
    "patron:top",
    59 minutes,
  ) { loader =>
    _.refreshAfterWrite(60 minutes)
      .buildAsyncFuture {
        loader { _ =>
          chargeColl
            .aggregateList(
              maxDocs = topPatronUserIdsNb * 2,
              readPreference = ReadPreference.secondaryPreferred,
            ) { framework =>
              import framework._
              Match($doc("userId" $exists true)) -> List(
                GroupField("userId")("total" -> SumField("cents")),
                Sort(Descending("total")),
                Limit(topPatronUserIdsNb * 3 / 2),
              )
            }
            .dmap {
              _.flatMap { _.getAsOpt[User.ID]("_id") }
            } flatMap filterUserIds dmap (_ take topPatronUserIdsNb)
        }
      }
  }

  def topPatronUserIds: Fu[List[User.ID]] = topPatronUserIdsCache.get {}

  private def filterUserIds(ids: List[User.ID]): Fu[List[User.ID]] = {
    val dedup = ids.distinct
    userRepo.filterByEnabledPatrons(dedup) map { enableds =>
      dedup filter enableds.contains
    }
  }

  private def addCharge(charge: Charge): Funit =
    chargeColl.insert.one(charge).void >>- {
      recentChargeUserIdsCache.invalidateUnit()
      monthlyGoalApi.get foreach { m =>
        lila.mon.plan.goal.update(m.goal.value)
        lila.mon.plan.current.update(m.current.value)
        lila.mon.plan.percent.update(m.percent)
        if (charge.isPayPal) lila.mon.plan.paypal.record(charge.cents.value)
      }
    }

  private def setDbUserPlan(user: User, plan: lila.user.Plan): Funit =
    userRepo.setPlan(user, plan) >>- lightUserApi.invalidate(user.id)

  def userPatron(user: User): Fu[Option[Patron]] = patronColl.one[Patron]($id(user.id))

}

object PlanApi {

  sealed trait SyncResult
  object SyncResult {
    case object ReloadUser                    extends SyncResult
    case class Synced(patron: Option[Patron]) extends SyncResult
  }
}
