package lila.simul

import java.time.Instant

import shogi.format.forsyth.Sfen
import shogi.variant.Variant

import lila.rating.Perf
import lila.rating.PerfType
import lila.user.User

case class Simul(
    _id: Simul.ID,
    name: String,
    status: SimulStatus,
    clock: SimulClock,
    applicants: List[SimulApplicant],
    pairings: List[SimulPairing],
    variants: List[Variant],
    position: Option[Sfen],
    createdAt: Instant,
    estimatedStartAt: Option[Instant] = None,
    hostId: String,
    hostRating: Int,
    hostProvisional: Option[Boolean] = None, // missing in older simuls
    hostGameId: Option[String],              // game the host is focusing on
    startedAt: Option[Instant],
    finishedAt: Option[Instant],
    hostSeenAt: Option[Instant],
    color: Option[String],
    proMode: Option[Boolean],
    text: String,
    team: Option[String],
) {
  def id = _id

  def isCreated = !isStarted

  def isStarted = startedAt.isDefined

  def isFinished = status == SimulStatus.Finished

  def isRunning = status == SimulStatus.Started

  def hasApplicant(userId: String) = applicants.exists(_ is userId)

  def hasPairing(userId: String) = pairings.exists(_ is userId)

  def hasUser(userId: String) = hasApplicant(userId) || hasPairing(userId)

  def addApplicant(applicant: SimulApplicant) =
    Created {
      if (
        !hasApplicant(applicant.player.user) && !isHost(applicant.player.user) && variants.has(
          applicant.player.variant,
        )
      )
        copy(applicants = applicants :+ applicant)
      else this
    }

  def removeApplicant(userId: String) =
    Created {
      copy(applicants = applicants filterNot (_ is userId))
    }

  def accept(userId: String, accepted: Boolean) =
    Created {
      copy(applicants = applicants map {
        case a if a is userId => a.copy(accepted = accepted)
        case a                => a
      })
    }

  def removePairing(userId: String) =
    copy(pairings = pairings.filterNot(_ is userId)).finishIfDone

  def nbAccepted = applicants.count(_.accepted)

  def isFull = nbAccepted >= lila.game.Game.maxPlayingRealtime

  def startable = isCreated && nbAccepted > 1

  def popular = nbAccepted >= 3

  def veryPopular = nbAccepted >= 8

  def start =
    startable option copy(
      status = SimulStatus.Started,
      startedAt = nowInstant.some,
      applicants = Nil,
      pairings = {
        val accepted = applicants.filter(_.accepted)
        // random: colors are balanced, but shuffled so they don't follow the application order
        val colors = hostColor.fold(
          scala.util.Random.shuffle(
            accepted.indices.toList.map(i => shogi.Color.fromSente(i % 2 == 0)),
          ),
        )(c => accepted.map(_ => c))
        accepted.zip(colors) map { case (a, c) => SimulPairing(a.player).copy(hostColor = c) }
      },
      hostSeenAt = none,
    )

  def updatePairing(gameId: String, f: SimulPairing => SimulPairing) =
    copy(
      pairings = pairings collect {
        case p if p.gameId == gameId => f(p)
        case p                       => p
      },
    ).finishIfDone

  def ejectCheater(userId: String): Option[Simul] =
    hasUser(userId) option removeApplicant(userId).removePairing(userId)

  private def finishIfDone =
    if (isStarted && pairings.forall(_.finished))
      copy(
        status = SimulStatus.Finished,
        finishedAt = nowInstant.some,
        hostGameId = none,
      )
    else this

  def gameIds = pairings.map(_.gameId)

  def variantRich = variants.sizeIs > 3

  // none when provisional or unknown
  def hostStableRating: Option[Int] = hostProvisional.has(false) option hostRating

  def isHost(userOption: Option[User]): Boolean = userOption ?? isHost
  def isHost(user: User): Boolean               = user.id == hostId
  def isHost(userId: User.ID): Boolean          = userId == hostId

  def playingPairings = pairings filterNot (_.finished)

  def hostColor: Option[shogi.Color] = color flatMap shogi.Color.fromName

  def setPairingHostColor(gameId: String, hostColor: shogi.Color) =
    updatePairing(gameId, _.copy(hostColor = hostColor))

  private def Created(s: => Simul): Simul = if (isCreated) s else this

  def wins   = pairings.count(p => p.finished && p.wins.has(false))
  def draws  = pairings.count(p => p.finished && p.status != shogi.Status.Aborted && p.wins.isEmpty)
  def losses = pairings.count(p => p.finished && p.wins.has(true))
  def ongoing = pairings.count(_.ongoing)
}

object Simul {

  type ID = String

  case class OnStart(simul: Simul) extends AnyVal

  def hostPerfOf(host: User, variants: List[Variant]): Perf =
    host.perfs.bestPerfIn {
      variants.map { variant =>
        PerfType.from(
          variant = variant,
          hasClock = true,
        )
      } ::: List(PerfType.RealTime)
    }

  def make(
      host: User,
      name: String,
      clock: SimulClock,
      variants: List[Variant],
      position: Option[Sfen],
      color: String,
      proMode: Boolean,
      text: String,
      estimatedStartAt: Option[Instant],
      team: Option[String],
  ): Simul = {
    val hostPerf = hostPerfOf(host, variants)
    Simul(
      _id = lila.common.ThreadLocalRandom nextString 8,
      name = name,
      status = SimulStatus.Created,
      clock = clock,
      hostId = host.id,
      hostRating = hostPerf.intRating,
      hostProvisional = hostPerf.provisional.some,
      hostGameId = none,
      createdAt = nowInstant,
      estimatedStartAt = estimatedStartAt,
      variants = if (position.isDefined) variants.take(1) else variants,
      position = position,
      applicants = Nil,
      pairings = Nil,
      startedAt = none,
      finishedAt = none,
      hostSeenAt = nowInstant.some,
      color = color.some,
      proMode = proMode.some,
      text = text,
      team = team,
    )
  }

}
