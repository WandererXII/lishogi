package lila.plan

import play.api.data.Forms._
import play.api.data._

import cats.implicits._

object PlanForm {

  val subscrCancel = "subscr_cancel"

  private val chargeTxnTypes =
    Set("express_checkout", "web_accept", "recurring_payment", "subscr_payment")
  private val txnTypes = chargeTxnTypes + subscrCancel
  // ignored types = subscr_eot, subscr_signup, ...

  val ipn = Form(
    mapping(
      "txn_id"         -> optional(nonEmptyText),
      "subscr_id"      -> optional(nonEmptyText),
      "txn_type"       -> text.verifying("Invalid txn type", txnTypes contains _),
      "mc_gross"       -> optional(bigDecimal),
      "mc_fee"         -> optional(bigDecimal),
      "mc_currency"    -> optional(text),
      "payment_status" -> optional(text),
      "custom"         -> optional(text),
      "payer_email"    -> optional(nonEmptyText),
      "first_name"     -> optional(text),
      "last_name"      -> optional(text),
    )(Ipn.apply)(Ipn.unapply)
      // a cancel notice carries no amounts; charges must have them
      .verifying(
        "Missing mc_gross or mc_fee",
        ipn => ipn.isCancel || (ipn.gross.isDefined && ipn.fee.isDefined),
      ),
  )

  case class Ipn(
      txnId: Option[String],
      subId: Option[String],
      txnType: String,
      gross: Option[BigDecimal],
      fee: Option[BigDecimal],
      currency: Option[String],
      paymentStatus: Option[String],
      userId: Option[String],
      email: Option[String],
      firstName: Option[String],
      lastName: Option[String],
  ) {

    def name = (firstName, lastName) mapN { _ + " " + _ }

    def isCancel = txnType == subscrCancel

    def grossCents = gross.fold(0)(g => (g * 100).toInt)

  }
}
