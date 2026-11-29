package lila.i18n

import play.api.i18n.Lang

import org.specs2.mutable.Specification

class LangPickerAuditTest extends Specification {

  val ptPT = Lang("pt", "PT")
  val ptBR = Lang("pt", "BR")
  val nb   = Lang("nb", "NO")

  "ticket 02" should {
    "query codes round-trip" in {
      queryLangCode(ptPT) must_== "pt-PT"
      queryLangCode(ptBR) must_== "pt"
      I18nLangPicker.byQuery("pt-PT") must beSome(ptPT)
      I18nLangPicker.byQuery("pt") must beSome(ptBR)
      I18nLangPicker.byStr("en") must beSome(enLang)
      queryLangCode(Lang("zh", "TW")) must_== "zh-Hant"
      queryLangCode(Lang("zh", "CN")) must_== "zh-Hans"
      LangList.translated.keys.forall(l =>
        I18nLangPicker.byQuery(queryLangCode(l)).contains(l),
      ) must beTrue
      LangList.translatedAlternativeHrefLangCodes must contain("pt")
    }
  }
  "ticket 03" should {
    "names for missing langs" in {
      LangList.name(Lang("bg", "BG")) must_== "български език"
      LangList.nameByStr("bg") must_== "български език"
      LangList.nameByStr("bg-BG") must_== "български език"
      LangList.nameByStr("de") must_== "Deutsch"
      LangList.nameByStr("pt") must_== "Português (BR)"
      LangList.nameByStr("xx") must_== "xx"
      LangList.nameByStr("nn") must_== "Norsk nynorsk"
      LangList.nameByStr("nn-NO") must_== "Norsk nynorsk"
      LangList.nameByStr("en-US") must_== "English (US)"
      LangList.nameByStr("zh-Hans") must_== "中文"
      LangList.nameByStr("zh-Hant") must_== "繁體中文"
      LangList.nameByStr("de-AT") must_== "Deutsch"
      I18nLangPicker.byStr("bg") must beNone
    }
  }
  "ticket 05" should {
    "no duplicates" in {
      val codes = LangList.allByLangCodesSorted.map(_._1)
      codes.distinct.size must_== codes.size
      codes.take(2) must_== List("en", "ja")
      LangList.allByLangCodesSorted.toMap.get("en") must beSome("English")
    }
  }
  "ticket 06" should {
    "norwegian" in {
      I18nLangPicker.byStr("no") must beSome(nb)
      I18nLangPicker.byStr("nn") must beSome(nb)
      I18nLangPicker.byStr("no-NO") must beSome(nb)
      I18nLangPicker.byStr("nb") must beSome(nb)
      LangList.translatedPopular.indexOf(nb) must be_<(30)
    }
  }
}
