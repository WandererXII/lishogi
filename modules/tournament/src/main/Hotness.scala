package lila.tournament

import org.joda.time.DateTime

// How much a tournament deserves attention right now.
// Sessions (arenas, short real time events) are worth joining for as long as they run.
// Long events (round-robins and organized tournaments lasting days or months)
// are worth joining around their start, no matter how many players they have.
private[tournament] object Hotness {

  private val maxTimeScore      = 36d
  private val hoursConstant     = 0.15
  private val playerScaler      = 2
  private val maxPlayerScore    = 30 // so that big events don't stay on top forever
  private val longEventDays     = 3d // how quickly running long events fade
  private val daysCutoff        = 21
  private val sessionMaxMinutes = 12 * 60

  def isSession(t: Tournament) =
    t.isArena || (!t.isCorrespondence && t.minutes <= sessionMaxMinutes)

  def isOver(t: Tournament) = t.isFinished || !t.finishesAt.isAfterNow

  def hasBegun(t: Tournament) = !t.startsAt.isAfterNow

  def minutesRunning(t: Tournament, now: DateTime = DateTime.now): Double =
    (now.getMillis - t.startsAt.getMillis) / 60000d

  // too late to join and get some games in
  def endsSoon(t: Tournament) =
    isSession(t) && hasBegun(t) &&
      t.secondsToFinish < (t.minutes * 60 / 6 atLeast 5 * 60 atMost 20 * 60)

  def isPrivate(t: Tournament) = t.isPrivate || t.conditions.teamMember.isDefined

  def isJoinable(t: Tournament) = t.notFull && !t.closed && !isPrivate(t)

  // long events nobody joined, even after a day
  def isDead(t: Tournament) =
    t.nbPlayers == 0 && !isSession(t) && minutesRunning(t) > 24 * 60

  // Hottest first. Scores change with time, so they are computed once and not on each comparison
  def sort(tours: List[Tournament]): List[Tournament] = {
    val now = DateTime.now
    tours
      .sortBy(_.startsAt.getMillis)
      .map(t => t -> -score(t, now))
      .sortBy(_._2)
      .map(_._1)
  }

  // higher is hotter
  def score(t: Tournament, now: DateTime = DateTime.now): Double = {
    val players = (t.nbPlayers > 1) ?? (t.nbPlayers * playerScaler atMost maxPlayerScore)
    val base =
      if (!hasBegun(t)) upcomingTimeScore(t, now) + players
      else {
        val remaining = (1 - minutesRunning(t, now) / (t.minutes atLeast 1)) atLeast 0 atMost 1
        if (endsSoon(t)) players / 2d
        else if (isSession(t)) maxTimeScore * (1 + remaining) / 2 + players
        else {
          val daysRunning = minutesRunning(t, now) / 60 / 24
          (maxTimeScore / 2 + players) * remaining * math.exp(-daysRunning / longEventDays)
        }
      }
    val emptyPenalty = (hasBegun(t) && t.nbPlayers == 0) ?? 5
    base * (if (isJoinable(t)) 1 else 0.5) - emptyPenalty - farOffPenalty(t, now)
  }

  private def upcomingTimeScore(t: Tournament, now: DateTime) =
    maxTimeScore * math.exp(-hoursConstant * hoursToStart(t, now))

  private def farOffPenalty(t: Tournament, now: DateTime): Double = {
    val days = hoursToStart(t, now) / 24
    if (days > daysCutoff) days atMost 30 else 0
  }

  private def hoursToStart(t: Tournament, now: DateTime): Double =
    -minutesRunning(t, now) / 60 atLeast 0
}
