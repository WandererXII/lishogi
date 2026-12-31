package lila.streamer

import org.specs2.mutable.Specification

import lila.streamer.Streamer.Approval
import lila.streamer.Streamer.Decision

class StreamerFormTest extends Specification {

  private val awaiting = Approval(
    requested = true,
    granted = false,
    ignored = false,
    tier = 3,
    chatEnabled = true,
    lastGrantedAt = None,
  )

  "decision form" should {
    def bind(d: String) = StreamerForm.decisionForm.bind(Map("decision" -> d))
    "accept known decisions" in {
      Decision.all.map(d => bind(d.key).value) must_== Decision.all.map(Some(_))
    }
    "reject unknown decisions" in {
      bind("foo").hasErrors must beTrue
      bind("").hasErrors must beTrue
    }
  }

  "approval" should {
    "be granted" in {
      val a = awaiting.copy(ignored = true).after(Decision.Approve)
      (a.granted, a.requested, a.ignored, a.tier) must_== ((true, false, false, 3))
      a.lastGrantedAt must beSome
    }
    "be featured on first approval" in {
      awaiting.copy(tier = 0).after(Decision.Approve).tier must_== 1
    }
    "stay unfeatured when approved again" in {
      val a = awaiting.after(Decision.Approve).copy(tier = 0)
      a.after(Decision.Approve).tier must_== 0
      a.after(Decision.Decline).after(Decision.Approve).tier must_== 0
    }
    "not change tier if already approved" in {
      awaiting.copy(granted = true, tier = 0).after(Decision.Approve).tier must_== 0
    }
    "be declined, then requested again" in {
      val a = awaiting.after(Decision.Decline)
      a must_== awaiting.copy(requested = false)
      a.copy(requested = true).inQueue must beTrue
    }
    "be removed" in {
      awaiting.after(Decision.Approve).after(Decision.Decline).granted must beFalse
    }
    "stay out of the queue while ignored" in {
      val a = awaiting.after(Decision.Ignore).copy(requested = true)
      a.inQueue must beFalse
      a.after(Decision.Unignore).inQueue must beTrue
    }
  }
}
