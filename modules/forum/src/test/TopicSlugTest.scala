package lila.forum

import org.specs2.mutable.Specification

class TopicSlugTest extends Specification {
  "topic slug" should {
    "avoid the new topic page" in {
      List("Form", "form", " FORM ", "Form!").map(Topic.nameToId) must contain(
        beEqualTo("n-form"),
      ).forall
      Topic.nameToId("Form 2") must_== "form-2"
      Topic.nameToId("Formation") must_== "formation"
      Topic.nameToId("My topic") must_== "my-topic"
    }
  }
}
