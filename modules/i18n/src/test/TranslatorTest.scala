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
      Translator.frag.plural("search:xGamesFound", 0, Seq("0"), en).render must_== "0 games found"
      Translator.frag
        .plural("search:xGamesFound", 0, Seq("0"), fr)
        .render must_== "0 partie trouvée"
      Translator.frag
        .plural("search:xGamesFound", 1, Seq("1"), fr)
        .render must_== "1 partie trouvée"
    }
    "show the actual search count when a form covers multiple numbers" in {
      val omitted = for {
        lang   <- Registry.langs.toList
        counts <- (0 to 200).groupBy(n => I18nQuantity(lang, n)).values
        if counts.size > 1
        n = counts.head
        if !Translator.txt.plural("search:xGamesFound", n, Seq(n), lang).contains(n.toString)
      } yield (lang.code, n)
      omitted must beEmpty
    }
    "cover every selected form without fallback" in {
      val missing = for {
        (lang, messages) <- Registry.all.toList
        key              <- List("search:xGamesFound", "team:teamLeaders", "nbOnlineBots")
        quantity         <- (0 to 200).map(n => I18nQuantity(lang, n)).distinct
        if !(messages.get(key) match {
          case p: Plurals => p.messages.contains(quantity)
          case _          => false
        })
      } yield (lang.code, key, quantity)
      missing must beEmpty
    }
    "use a standalone team management label" in {
      Translator.txt.literal("team:teamLeadersHeading", Nil, en) must_== "Team leaders"
      Translator.txt.plural("team:teamLeaders", 1, Seq(1), en) must_== "Team leader"
      Translator.txt.plural("team:teamLeaders", 2, Seq(2), en) must_== "Team leaders"
    }
  }
}
