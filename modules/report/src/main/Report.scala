package lila.report

import cats.data.NonEmptyList
import org.joda.time.DateTime

import lila.common.Iso
import lila.user.User
import lila.user.UserMarks

case class Report(
    _id: Report.ID, // also the url slug
    user: User.ID,  // the reportee
    reason: Reason,
    room: Room,
    atoms: NonEmptyList[Report.Atom], // most recent first
    score: Report.Score,
    open: Boolean,
    processedBy: Option[User.ID],
) extends Reason.WithReason {

  import Report.Atom
  import Report.Score

  implicit private val ordering: Ordering.Double.TotalOrdering.type =
    scala.math.Ordering.Double.TotalOrdering

  def id   = _id
  def slug = _id

  def closed  = !open
  def suspect = SuspectId(user)

  // Moving a report to the X-files doesn't change which automatic marks keep it closed.
  private[report] def closedByMark(marks: UserMarks): Boolean =
    Room(reason) match {
      case Room.Cheat | Room.Print => marks.engine || marks.alt
      case Room.Comm               => marks.troll || marks.alt
      case _                       => false
    }

  def add(atom: Atom) =
    atomBy(atom.by)
      .fold(copy(atoms = atom :: atoms)) { existing =>
        if (existing.text contains atom.text) this
        else
          copy(
            atoms = {
              existing.copy(
                at = atom.at,
                score = atom.score,
                text =
                  if (existing.text.length + atom.text.length > Atom.maxTextLength) existing.text
                  else s"${existing.text}\n\n${atom.text}",
              ) :: atoms.toList.filterNot(_.by == atom.by)
            }.toNel | atoms,
          )
      }
      .recomputeScore

  def recomputeScore =
    copy(
      score = atoms.toList.foldLeft(Score(0))(_ + _.score),
    )

  def recentAtom: Atom = atoms.head
  def bestAtoms(nb: Int): List[Atom] =
    atoms.toList.sortBy { a =>
      (-a.score.value, -a.at.getSeconds)
    } take nb
  def atomBy(reporterId: ReporterId): Option[Atom] = atoms.toList.find(_.by == reporterId)

  def process(by: User) =
    copy(
      open = false,
      processedBy = by.id.some,
    )

  def userIds: List[User.ID] = user :: atoms.toList.map(_.by.value)

  def boostWith: Option[User.ID] =
    (reason == Reason.Boost) ?? {
      atoms.toList.filter(_.byLishogi).map(_.text).flatMap(_.linesIterator).collectFirst {
        case Report.farmWithRegex(userId)    => userId
        case Report.sandbagWithRegex(userId) => userId
      }
    }
}

object Report {

  type ID = String

  case class Score(value: Double) extends AnyVal {
    def +(s: Score) = Score(s.value + value)
    def color =
      if (value >= 150) "red"
      else if (value >= 100) "orange"
      else if (value >= 50) "yellow"
      else "green"
  }
  implicit val scoreIso: Iso.DoubleIso[Score] = lila.common.Iso.double[Score](Score.apply, _.value)

  case class Atom(
      by: ReporterId,
      text: String,
      score: Score,
      at: DateTime,
  ) {
    def simplifiedText = text.linesIterator.filterNot(_ startsWith "[AUTOREPORT]") mkString "\n"

    def byHuman = !byLishogi

    def byLishogi = by == ReporterId.lishogi
  }
  object Atom {
    // bounds how far repeated reports by one reporter can grow their atom
    val maxTextLength = 5000
  }

  // reports of one suspect, either all open or all closed
  case class OfSuspect(suspect: Suspect, reports: NonEmptyList[Report], isOnline: Boolean) {

    def open = reports.head.open

    def urgency: Int =
      reports.toList.map(_.score.value).max.toInt +
        (isOnline ?? 1000) +
        (!open ?? Int.MinValue)

    def userIds = reports.toList.flatMap(_.userIds)
  }

  case class ByAndAbout(by: List[Report], about: List[Report]) {
    def userIds = by.flatMap(_.userIds) ::: about.flatMap(_.userIds)
  }

  case class Candidate(
      reporter: Reporter,
      suspect: Suspect,
      reason: Reason,
      text: String,
  ) extends Reason.WithReason {
    def scored(score: Score) = Candidate.Scored(this, score)
    def isAutomatic          = reporter.id == ReporterId.lishogi
    def isAutoComm           = isAutomatic && isComm
    def isCommFlag           = text contains Reason.Comm.flagText
  }

  object Candidate {
    case class Scored(candidate: Candidate, score: Score) {
      def withScore(f: Score => Score) = copy(score = f(score))
      def atom =
        Atom(
          by = candidate.reporter.id,
          text = candidate.text,
          score = score,
          at = DateTime.now,
        )
    }
  }

  def make(c: Candidate.Scored, existing: Option[Report]) =
    c match {
      case c @ Candidate.Scored(candidate, score) =>
        existing.fold(
          Report(
            _id = lila.common.ThreadLocalRandom nextString 8,
            user = candidate.suspect.user.id,
            reason = candidate.reason,
            room = Room(candidate.reason),
            atoms = NonEmptyList.one(c.atom),
            score = score,
            open = true,
            processedBy = none,
          ),
        )(_ add c.atom)
    }

  private val farmWithRegex =
    s""". points from @(${User.usernameRegex.pattern}) """.r.unanchored
  private val sandbagWithRegex =
    s""". winning player @(${User.usernameRegex.pattern}) """.r.unanchored
}
