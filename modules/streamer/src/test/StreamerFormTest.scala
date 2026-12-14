package lila.streamer

import org.specs2.mutable.Specification

class StreamerFormTest extends Specification {

  "approval.quick" should {
    "reject unknown values and accept approve/decline" in {
      def bind(q: String) =
        StreamerForm.emptyUserForm.bind(
          Map(
            "name"               -> "Alice",
            "listed"             -> "true",
            "approval.granted"   -> "false",
            "approval.requested" -> "true",
            "approval.ignored"   -> "false",
            "approval.chat"      -> "true",
            "approval.quick"     -> q,
          ),
        )
      bind("foo").hasErrors must beTrue
      bind("approve").hasErrors must beFalse
      bind("decline").value.flatMap(_.approval).flatMap(_.quick) must_== Some("decline")
    }
  }
}
