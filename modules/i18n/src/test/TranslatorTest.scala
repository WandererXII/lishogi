package lila.i18n

import play.api.i18n.Lang

import org.specs2.mutable.Specification
import scalatags.Text.all._

class TranslatorTest extends Specification {

  val en = enLang
  val pl = Lang("pl", "PL")
  val cs = Lang("cs", "CZ")
  val fr = Lang("fr", "FR")

  "escapeArgs" should {
    "render SeqFrag args" in {
      Translator.frag.literal("depthX", Seq(frag(b("x"), "<y>")), en).render must_==
        "Depth <b>x</b>&lt;y&gt;"
    }
    "keep TypedTag, RawFrag, numbers" in {
      Translator.frag
        .literal("depthX", Seq(strong("a")), en)
        .render must_== "Depth <strong>a</strong>"
      Translator.frag.literal("depthX", Seq(RawFrag("<i>")), en).render must_== "Depth <i>"
      Translator.frag.literal("depthX", Seq(5), en).render must_== "Depth 5"
      Translator.frag.literal("depthX", Seq("<s>"), en).render must_== "Depth &lt;s&gt;"
    }
  }

  "plural keys" should {
    "nbMoves" in {
      Translator.txt.plural("nbMoves", 1, Seq(1), en) must_== "1 move"
      Translator.txt.plural("nbMoves", 1, Seq(1), pl) must_== "1 ruch"
      Translator.txt.plural("nbMoves", 2, Seq(2), pl) must_== "2 ruchy"
      Translator.txt.plural("nbMoves", 5, Seq(5), pl) must_== "5 ruchów"
    }
    "xGamesFound" in {
      Translator.frag.plural("search:xGamesFound", 1, Seq("1"), en).render must_== "One game found"
      Translator.frag.plural("search:xGamesFound", 3, Seq("3"), cs).render must_== "Nalezeny 3 hry"
      Translator.frag.literal("search:xGamesFound", Seq(0), en).render must_== "0 games found"
      Translator.frag.literal("search:xGamesFound", Seq(0), fr).render must_== "0 parties trouvées"
    }
  }
}
