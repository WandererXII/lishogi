package lila.db

import java.time.Instant

import org.specs2.mutable.Specification
import reactivemongo.api.bson._

import lila.db.dsl._

class DateBSONTest extends Specification {

  private case class Dated(d: Instant, o: Option[Instant])
  private val macroHandler = Macros.handler[Dated]

  private def date(millis: Long) = Instant.ofEpochMilli(millis)

  // 1761440400000 is in the hour repeated by the autumn clock change in Europe
  private val samples = List(0L, -1L, -62135596800000L, 1700000000000L, 1700000000123L,
    1761436800000L, 1761440400000L, 1774746000000L, 253402300799999L)

  "stored dates" should {
    "be BSON dates in epoch millis" in {
      samples.map(s => implicitly[BSONHandler[Instant]].writeTry(date(s)).get) must_==
        samples.map(BSONDateTime(_))
      samples.map(s => lila.db.BSON.writer.date(date(s))) must_== samples.map(BSONDateTime(_))
    }
    "be read as the same instant" in {
      samples.map { s =>
        implicitly[BSONHandler[Instant]].readTry(BSONDateTime(s)).get.toEpochMilli
      } must_== samples
      samples.map(s =>
        new lila.db.BSON.Reader($doc("d" -> BSONDateTime(s))).date("d").toEpochMilli,
      ) must_==
        samples
    }
    "round trip through a macro handler" in {
      samples.map { s =>
        val doc  = $doc("d" -> BSONDateTime(s), "o" -> BSONDateTime(s))
        val read = macroHandler.readTry(doc).get
        (read.d.toEpochMilli, read.o.map(_.toEpochMilli), macroHandler.writeTry(read).get == doc)
      } must_== samples.map(s => (s, Some(s), true))
    }
    "be optional" in {
      new lila.db.BSON.Reader($empty).dateO("d") must beNone
      macroHandler.readTry($doc("d" -> BSONDateTime(1L))).get.o must beNone
    }
    "refuse other types" in {
      List(BSONLong(1700000000123L), BSONString("2023-11-14"), BSONInteger(1)).forall {
        implicitly[BSONHandler[Instant]].readTry(_).isFailure
      } must beTrue
    }
    "be used in queries" in {
      $doc("d" $gt date(1700000000123L)) must_== $doc(
        "d" -> $doc("$gt" -> BSONDateTime(1700000000123L)),
      )
    }
  }
}
