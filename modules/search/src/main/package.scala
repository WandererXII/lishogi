package lila

package object search extends PackageObject {

  // Elasticsearch rejects searches past index.max_result_window, 10,000 by default
  val maxResultWindow = 10_000
}
