package lila.article

import org.specs2.mutable.Specification

class MarkdownLinkSafetyTest extends Specification {

  def render(text: String) = Markdown.render(text)
  def href(url: String) = {
    val out = render(s"[x]($url)")
    """href="([^"]*)"""".r.findFirstMatchIn(out).map(_.group(1)).getOrElse(s"NO HREF: $out")
  }

  "tracking parameters" should {
    "keep following params" in {
      href("https://a.com/p?utm_source=n&page=2") === "https://a.com/p?page=2"
    }
    "remove values with non-word chars" in {
      href("https://a.com/p?utm_source=news-letter") === "https://a.com/p"
      href("https://a.com/?_ga=2.1234.5678") === "https://a.com/"
      href("https://a.com/p?utm_campaign=a%20b+c") === "https://a.com/p"
    }
    "keep params around and the fragment" in {
      href("https://a.com/p?a=1&utm_medium=x-y&b=2#sec") === "https://a.com/p?a=1&amp;b=2#sec"
      href("https://a.com/p?utm_medium=x#sec") === "https://a.com/p#sec"
    }
    "not touch similar names or urls without tracking" in {
      href("https://a.com/p?utm=1&my_ga=2") === "https://a.com/p?utm=1&amp;my_ga=2"
      href("https://a.com/p?q=utm_source%3Dx") === "https://a.com/p?q=utm_source%3Dx"
      href("https://a.com/p") === "https://a.com/p"
    }
    "multiple and case-insensitive" in {
      href("https://a.com?UTM_Source=x&utm_medium=y&gclid=abc") === "https://a.com"
    }
    "autolinks" in {
      render("see https://a.com/p?utm_source=n&page=2 now") must contain(
        """href="https://a.com/p?page=2"""",
      )
    }
  }

  "script links" should {
    "not render any case of javascript:" in {
      List(
        "javascript:alert(1)",
        "JavaScript:alert(1)",
        "JAVASCRIPT:alert(1)",
        "vbscript:msgbox(1)",
        "VBScript:msgbox(1)",
        "data:text/html,<script>alert(1)</script>",
        "Data:text/html;base64,PHNjcmlwdD4=",
        "&#106;avascript:alert(1)",
        "&#x4A;avascript:alert(1)",
        "java%09script:alert(1)",
        "<java\tscript:alert(1)>",
        "<JavaScript:alert(1)>",
      ) foreach { url =>
        val out = render(s"[x]($url) ![y]($url)").toLowerCase
        out must not contain "=\"javascript:"
        out must not contain "=\"vbscript:"
        out must not contain "href=\"data:"
        out must not contain "src=\"data:"
      }
      ok
    }
    "reference links and autolinks" in {
      val out =
        render("[x][r] ![y][r] <JavaScript:alert(1)>\n\n[r]: JavaScript:alert(1)").toLowerCase
      out must not contain "=\"javascript:"
      out must not contain "href="
    }
    "keep normal links and images" in {
      render("[x](https://a.com) ![y](https://a.com/i.png) [z](/article)") must contain(
        """href="https://a.com"""",
      ) and contain("""src="https://a.com/i.png"""") and contain("""href="/article"""")
    }
  }
}
