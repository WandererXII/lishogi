package lila.challenge

import play.api.i18n.Lang

import lila.i18n.I18nKeys
import lila.pref.Pref
import lila.rating.PerfType
import lila.relation.Block
import lila.relation.Follow
import lila.user.User

case class ChallengeDenied(dest: User, reason: ChallengeDenied.Reason)

object ChallengeDenied {

  sealed trait Reason

  object Reason {
    case object YouAreAnon                         extends Reason
    case object YouAreBlocked                      extends Reason
    case object TheyDontAcceptChallenges           extends Reason
    case class RatingOutsideRange(perf: PerfType)  extends Reason
    case class RatingIsProvisional(perf: PerfType) extends Reason
    case object FriendsOnly                        extends Reason
    case object SelfChallenge                      extends Reason
  }

  def translated(d: ChallengeDenied)(implicit lang: Lang): String =
    d.reason match {
      case Reason.YouAreAnon    => I18nKeys.registerToSendChallenges.txt()
      case Reason.YouAreBlocked => I18nKeys.youCannotChallengeX.txt(d.dest.titleUsername)
      case Reason.TheyDontAcceptChallenges =>
        I18nKeys.xDoesNotAcceptChallenges.txt(d.dest.titleUsername)
      case Reason.RatingOutsideRange(perf) =>
        I18nKeys.yourXRatingIsTooFarFromY.txt(perf.trans, d.dest.titleUsername)
      case Reason.RatingIsProvisional(perf) =>
        I18nKeys.cannotChallengeDueToProvisionalXRating.txt(perf.trans)
      case Reason.FriendsOnly =>
        I18nKeys.xOnlyAcceptsChallengesFromFriends.txt(d.dest.titleUsername)
      case Reason.SelfChallenge => "You cannot challenge yourself."
    }
}

final class ChallengeGranter(
    prefApi: lila.pref.PrefApi,
    relationApi: lila.relation.RelationApi,
) {

  import ChallengeDenied.Reason._

  val ratingThreshold = 300

  // whether some kind of game would do: the limits of rating are those of one
  def canChallenge(from: User, dest: User)(implicit
      ec: scala.concurrent.ExecutionContext,
  ): Fu[Boolean] =
    apply(from.some, dest, PerfType.RealTime) dmap {
      _.map(_.reason) match {
        case None | Some(_: RatingOutsideRange) | Some(_: RatingIsProvisional) => true
        case _                                                                 => false
      }
    }

  def apply(
      fromOption: Option[User],
      dest: User,
      perfType: PerfType,
      prefSelector: Pref => Int = (pref: Pref) => pref.challenge,
  )(implicit
      ec: scala.concurrent.ExecutionContext,
  ): Fu[Option[ChallengeDenied]] =
    fromOption
      .fold[Fu[Option[ChallengeDenied.Reason]]](fuccess(YouAreAnon.some)) { from =>
        relationApi.fetchRelation(dest, from) zip
          prefApi.getPref(dest).map(prefSelector) map {
            case _ if from.id == dest.id   => SelfChallenge.some
            case (Some(Block), _)          => YouAreBlocked.some
            case (_, Pref.Challenge.NEVER) => TheyDontAcceptChallenges.some
            case (Some(Follow), _)         => none // always accept from followed
            case (_, _) if from.marks.engine && !dest.marks.engine => YouAreBlocked.some
            case (_, Pref.Challenge.FRIEND)                        => FriendsOnly.some
            case (_, Pref.Challenge.RATING) =>
              if (from.perfs(perfType).provisional || dest.perfs(perfType).provisional)
                RatingIsProvisional(perfType).some
              else {
                val diff = math.abs(from.perfs(perfType).intRating - dest.perfs(perfType).intRating)
                (diff > ratingThreshold) option RatingOutsideRange(perfType)
              }
            case (_, Pref.Challenge.ALWAYS) => none
            case _                          => none
          }
      }
      .map {
        _.map { ChallengeDenied(dest, _) }
      }
}
