package lila.search

import java.time.Instant

import lila.common.LilaTime

case class Index(name: String) extends AnyVal

case class Id(value: String) extends AnyVal

case class From(value: Int) extends AnyVal
case class Size(value: Int) extends AnyVal

case class SearchResponse(ids: List[String]) extends AnyVal

object SearchResponse {
  def apply(txt: String): SearchResponse = SearchResponse(txt.split(',').toList)
}

case class CountResponse(count: Int) extends AnyVal

object CountResponse {
  def apply(txt: String): CountResponse = CountResponse(~txt.toIntOption)
}

object Date {
  def format(date: Instant): String = LilaTime formatDateTime date
}
