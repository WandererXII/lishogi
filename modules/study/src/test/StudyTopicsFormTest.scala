package lila.study

import org.specs2.mutable.Specification

class StudyTopicsFormTest extends Specification {

  private def parse(str: String) = StudyTopics.fromForm(str).value.map(_.value)

  "topics form" should {
    "read tagify json" in {
      parse("""[{"value":"Yagura"},{"value":"Ibisha, x","other":1}]""") must_== List(
        "Yagura",
        "Ibisha, x",
      )
    }
    "read empty" in {
      parse("") must_== Nil
      parse("  ") must_== Nil
      parse("[]") must_== Nil
    }
    "read plain text" in {
      parse("Yagura, Ibisha,\r\nx, Yagura") must_== List("Yagura", "Ibisha")
      parse("2024") must_== List("2024")
      parse("[broken") must_== List("[broken")
    }
    "round trip the prefilled form" in {
      val topics = StudyTopics.fromStrs(List("Yagura", "Ibisha"))
      StudyTopics.fromForm(StudyForm.topicsForm(topics)("topics").value.get) must_== topics
    }
  }
}
