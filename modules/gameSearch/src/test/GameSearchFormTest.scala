package lila.gameSearch

import java.time.Instant

import org.specs2.mutable.Specification

class GameSearchFormTest extends Specification {

  private val search = (new GameSearchForm).search

  private def query(params: (String, String)*): Option[Query] =
    search.bind(params.toMap).fold(_ => None, _.nonEmptyQuery)

  private def range(params: (String, String)*) = {
    val date = search.bind(params.toMap).get.query.date
    (date.a.map(_.toEpochMilli), date.b.map(_.toEpochMilli))
  }
  private def millis(str: String) = Some(Instant.parse(str).toEpochMilli)
  private val dayStart            = millis("2026-12-10T00:00:00Z")
  private val dayEnd              = millis("2026-12-10T23:59:59.999Z")

  "clock filters" should {
    "make max byoyomi alone a search" in {
      query("clock.byoMax" -> "30").map(_.clock.byoMax) must_== Some(Some(30))
    }
    "make every other clock bound a search" in {
      List("initMin", "initMax", "incMin", "incMax", "byoMin").forall { f =>
        query(s"clock.$f" -> "30").isDefined
      } must beTrue
    }
    "not search without any filter" in {
      query() must beNone
    }
  }

  "date range" should {
    "cover a whole day" in {
      range("dateMin" -> "2026-12-10", "dateMax" -> "2026-12-10") must_== (dayStart -> dayEnd)
    }
    "allow open ranges" in {
      range("dateMax" -> "2026-12-10") must_== (None     -> dayEnd)
      range("dateMin" -> "2026-12-10") must_== (dayStart -> None)
    }
    "swap reversed bounds" in {
      range("dateMin" -> "2026-12-10", "dateMax" -> "2026-12-08") must_==
        (millis("2026-12-08T00:00:00Z") -> dayEnd)
    }
    "keep an exact time" in {
      val time = millis("2026-12-10T12:34:56Z")
      range("dateMax" -> time.get.toString) must_== (None -> time)
    }
    "survive extreme timestamps" in {
      range("dateMax" -> Long.MinValue.toString) must_== (None -> Some(Long.MinValue))
    }
    "keep the chosen day in the form" in {
      search.bind(Map("dateMax" -> "2026-12-10"))("dateMax").value must_== Some("2026-12-10")
    }
  }
}
