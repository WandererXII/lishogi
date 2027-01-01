package lila.common

import java.time.Instant

import play.api.data.Mapping
import play.api.libs.json._

import org.specs2.mutable.Specification

class FormDateTest extends Specification {

  private def at(iso: String): Instant = Instant.parse(iso)
  private def millis(iso: String)      = Instant.parse(iso).toEpochMilli

  private def bind(m: Mapping[Instant], str: String): Option[Long] =
    m.withPrefix("d").bind(Map("d" -> str)).toOption.map(_.toEpochMilli)

  private def unbind(m: Mapping[Instant], iso: String) =
    m.withPrefix("d").unbind(at(iso)).get("d")

  "date and time field" should {
    val field = Form.ISODateTimeOrTimestamp.isoDateTimeOrTimestamp

    "accept every offset style" in {
      val time = Some(millis("2026-07-05T12:34:56.789Z"))
      List("Z", "+0000", "+00:00", "+00").map { o =>
        bind(field, s"2026-07-05T12:34:56.789$o")
      } must_== List.fill(4)(time)
      bind(field, "2026-07-05T14:34:56.789+0200") must_== time
      bind(field, "2026-07-05T14:34:56.789+02:00") must_== time
      bind(field, "2026-07-05T07:04:56.789-05:30") must_== time
    }
    "accept short fields" in {
      bind(field, "2026-7-5T1:2:3.789Z") must_== Some(millis("2026-07-05T01:02:03.789Z"))
      bind(field, "2026-07-05T12:34:56.7Z") must_== Some(millis("2026-07-05T12:34:56.700Z"))
      bind(field, "2026-07-05T12:34:56.78Z") must_== Some(millis("2026-07-05T12:34:56.780Z"))
    }
    "accept a timestamp" in {
      bind(field, "1700000000123") must_== Some(1700000000123L)
      bind(field, "0") must_== Some(0L)
      bind(field, "-1") must_== Some(-1L)
    }
    "reject anything else" in {
      List(
        "",
        "tomorrow",
        "2026-07-05",
        "2026-07-05T12:34:56Z",
        "2026-07-05T12:34:56.789",
        "2026-07-05T12:34:56.7891Z",
        "2026-07-05 12:34:56.789Z",
        "2026-02-30T12:34:56.789Z",
        "2026-13-01T12:34:56.789Z",
        "2026-07-05T24:00:00.000Z",
        "2026-07-05T12:60:00.000Z",
      ).filter(bind(field, _).isDefined) must beEmpty
    }
    "be rendered in UTC with a numeric offset" in {
      unbind(field, "2026-07-05T12:34:56.789Z") must beSome("2026-07-05T12:34:56.789+0000")
      unbind(field, "2024-12-30T00:00:00Z") must beSome("2024-12-30T00:00:00.000+0000")
    }
  }

  "date field" should {
    val field = Form.ISODateOrTimestamp.isoDateOrTimestamp

    "accept a day, as its start in UTC" in {
      bind(field, "2026-07-05") must_== Some(millis("2026-07-05T00:00:00Z"))
      bind(field, "2026-7-5") must_== Some(millis("2026-07-05T00:00:00Z"))
      bind(field, "2024-02-29") must_== Some(millis("2024-02-29T00:00:00Z"))
      bind(field, "2024-12-30") must_== Some(millis("2024-12-30T00:00:00Z"))
    }
    "accept a timestamp" in {
      bind(field, "1700000000123") must_== Some(1700000000123L)
    }
    "reject anything else" in {
      List(
        "",
        "2026-02-29",
        "2026-02-30",
        "2026-04-31",
        "2026-13-01",
        "2026-07",
        "05/07/2026",
        "2026-07-05T00:00",
      ).filter(bind(field, _).isDefined) must beEmpty
    }
    "be rendered as a day in UTC" in {
      unbind(field, "2026-07-05T23:59:59.999Z") must beSome("2026-07-05")
      unbind(field, "2024-12-30T00:00:00Z") must beSome("2024-12-30")
    }
  }

  "json dates" should {
    "be numbers of epoch millis" in {
      import lila.common.Json.instantWrites
      play.api.libs.json.Json.obj("d" -> at("2023-11-14T22:13:20.123Z")) must_==
        JsObject(Map("d" -> JsNumber(1700000000123L)))
    }
  }
}
