package lila.report

import cats.data.NonEmptyList
import org.joda.time.DateTime
import org.specs2.mutable.Specification

class ReportAddTest extends Specification {

  private def atom(by: String, text: String, score: Double = 20) =
    Report.Atom(ReporterId(by), text, Report.Score(score), DateTime.now)

  private def report(a: Report.Atom) =
    Report(
      _id = "abcdefgh",
      user = "suspect",
      reason = Reason.Comm,
      room = Room.Comm,
      atoms = NonEmptyList.one(a),
      score = a.score,
      inquiry = None,
      open = true,
      processedBy = None,
    )

  "Report.add" should {
    "append a new text from the same reporter" in {
      val r = report(atom("alice", "one")) add atom("alice", "two")
      r.atoms.toList.map(_.text) must_== List("one\n\ntwo")
    }
    "stop growing one reporter's atom at the cap" in {
      val r = (1 to 500).foldLeft(report(atom("alice", "start"))) { (r, i) =>
        r add atom("alice", s"[FLAG] game/abcdefgh flagged line number $i")
      }
      r.atoms.size must_== 1
      r.atoms.head.text.length must be_<=(Report.Atom.maxTextLength)
      r.atoms.head.text must contain("number 1\n")
    }
    "still update score past the cap" in {
      val big = report(atom("lishogi", "x" * Report.Atom.maxTextLength, 10))
      val r   = big add atom("lishogi", "major insult", 60)
      r.atoms.head.text.length must_== Report.Atom.maxTextLength
      r.score must_== Report.Score(60)
    }
    "still record other reporters on a capped report" in {
      val big = report(atom("alice", "x" * Report.Atom.maxTextLength))
      val r   = big add atom("bob", "hello")
      r.atoms.toList.map(_.by.value) must_== List("bob", "alice")
      r.score must_== Report.Score(40)
    }
  }
}
