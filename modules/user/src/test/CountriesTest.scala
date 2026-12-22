package lila.user

import play.api.i18n.Lang

import org.specs2.mutable.Specification

import lila.i18n.LangList

class CountriesTest extends Specification {

  def name(code: String, lang: Lang) = Countries.name(Countries.map(code), lang)

  val japanese = Lang("ja", "JP")

  "country names" should {
    "stay unchanged in English" in {
      Countries.pairs(Lang("en", "GB")) must_== Countries.allPairs
      Countries.all.map(Countries.name(_, Lang("en", "US"))) must_== Countries.all.map(_.name)
    }
    "be localized" in {
      name("DE", japanese) must_== "ドイツ"
      Countries.pairs(japanese).toSet must contain("DE" -> "ドイツ")
    }
    "fall back to English" in {
      name("GB-SCT", japanese) must_== "Scotland"
      name("EU", japanese) must_== "European Union"
      name("XK", japanese) must_== "Kosovo"
      name("PS", japanese) must_== "Palestine"
    }
    "never be empty or a bare code" in {
      LangList.allLangs.keys.toList.flatMap { lang =>
        Countries.pairs(lang).collect {
          case (code, name) if name.isEmpty || name == code => s"${lang.code} $code"
        }
      } must beEmpty
    }
  }
}
