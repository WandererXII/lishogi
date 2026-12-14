package lila.appeal

import org.joda.time.DateTime
import org.specs2.mutable.Specification

class AppealLimitsTest extends Specification {

  val form = new AppealForm().text

  def appeal(suspectMsgs: Int, modMsgs: Int) =
    Appeal(
      _id = "suspect",
      msgs = (Vector.fill(suspectMsgs)(AppealMsg("suspect", "hi", DateTime.now)) ++
        Vector.fill(modMsgs)(AppealMsg("mod", "hi", DateTime.now))),
      status = Appeal.Status.Unread,
      createdAt = DateTime.now,
      updatedAt = DateTime.now,
    )

  "appeal form" should {
    "accept a message at the max length" in {
      form.bind(Map("text" -> "a" * Appeal.maxMsgLength)).hasErrors must beFalse
    }
    "reject a message over the max length" in {
      form.bind(Map("text" -> "a" * (Appeal.maxMsgLength + 1))).hasErrors must beTrue
    }
    "reject an empty message" in {
      form.bind(Map("text" -> "")).hasErrors must beTrue
    }
  }

  "canAddMsg" should {
    "allow below the suspect cap" in {
      appeal(Appeal.maxSuspectMsgs - 1, 0).canAddMsg must beTrue
    }
    "refuse at the suspect cap" in {
      appeal(Appeal.maxSuspectMsgs, 0).canAddMsg must beFalse
    }
    "not count mod messages" in {
      appeal(Appeal.maxSuspectMsgs - 1, 100).canAddMsg must beTrue
    }
  }
}
