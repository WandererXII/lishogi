package lila.article

import org.specs2.mutable.Specification

class MarkdownStackOverflowTest extends Specification {

  // run in a thread with a small stack so the overflow is reproducible
  private def renderSmallStack(text: String): String = {
    var out: Either[Throwable, String] = Left(new Exception("not run"))
    val t = new Thread(
      null,
      () =>
        out =
          try Right(Markdown.render(text))
          catch { case e: Throwable => Left(e) },
      "md",
      256 * 1024,
    )
    t.start()
    t.join()
    out.fold(throw _, identity)
  }

  val payload =
    """<meta http-equiv="refresh" content="0;url=https://evil"><form action="https://evil"><img src=x>"""

  "Markdown.render on overflow" should {
    "deeply nested list + html is escaped" in {
      val out = renderSmallStack("- " * 2000 + "x\n" + payload)
      out must not contain "<meta"
      out must not contain "<form"
      out must not contain "<img"
      out must contain("&lt;meta")
    }
    "nested ordered list" in {
      renderSmallStack("1. " * 6000 + payload) must not contain "<form"
    }
    "list/quote mix" in {
      renderSmallStack("- > " * 4000 + payload) must not contain "<img"
    }
    "max-length body" in {
      renderSmallStack(("- " * 10000).take(19900) + payload) must not contain "<meta"
    }
    "normal nesting still renders" in {
      renderSmallStack("- a\n  - b\n    - c") must contain("<ul>")
    }
  }
}
