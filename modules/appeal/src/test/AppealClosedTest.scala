package lila.appeal

import org.joda.time.DateTime
import org.specs2.mutable.Specification
import reactivemongo.api.bson._

class AppealClosedTest extends Specification {

  import BsonHandlers._

  val base = Appeal(
    _id = "suspect",
    msgs = Vector(AppealMsg("suspect", "hi", DateTime.now)),
    status = Appeal.Status.Unread,
    createdAt = DateTime.now,
    updatedAt = DateTime.now,
  )
  val modMsg = AppealMsg("mod", "answer", DateTime.now)

  "status handler" should {
    "read every status" in {
      Appeal.Status.all.map(s =>
        statusHandler.readTry(BSONString(s.key)).get,
      ) must_== Appeal.Status.all
    }
    "read an unknown status as closed" in {
      statusHandler.readTry(BSONString("open")).get must_== Appeal.Status.Closed
    }
  }

  "openStatus" should {
    "be unread when the suspect wrote last" in {
      base.openStatus must_== Appeal.Status.Unread
    }
    "be read when a mod wrote last" in {
      base.copy(msgs = base.msgs :+ modMsg).openStatus must_== Appeal.Status.Read
    }
    "not depend on the current status" in {
      base.copy(status = Appeal.Status.Muted).openStatus must_== Appeal.Status.Unread
    }
  }

  "isOpen" should {
    "be false only when closed" in {
      Appeal.Status.all.filterNot(s => base.copy(status = s).isOpen) must_== List(
        Appeal.Status.Closed,
      )
    }
  }
}
