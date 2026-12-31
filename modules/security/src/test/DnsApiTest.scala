package lila.security

import play.api.libs.json._

import org.specs2.mutable.Specification

import lila.common.Domain

class DnsApiTest extends Specification {

  private def mx(json: JsObject) = DnsApi.readAnswers(json) map DnsApi.readMx

  "DnsApi" should {
    "read mx records" in {
      mx(
        Json.obj(
          "Status" -> 0,
          "Answer" -> Json.arr(
            Json.obj("data" -> "10 mx1.example.com."),
            Json.obj("data" -> "20 mx2.example.com"),
          ),
        ),
      ) must beRight(List(Domain("mx1.example.com"), Domain("mx2.example.com")))
    }
    "read missing records and unknown domains as empty" in {
      mx(Json.obj("Status" -> 0)) must beRight(List.empty[Domain])
      mx(Json.obj("Status" -> 3)) must beRight(List.empty[Domain])
    }
    "fail on resolver errors" in {
      mx(Json.obj("Status" -> 2)) must beLeft
      mx(Json.obj("Status" -> 5)) must beLeft
      mx(Json.obj("error" -> "oops")) must beLeft
    }
  }
}
