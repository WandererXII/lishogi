package lila.i18n

import play.api.i18n.Lang

object LangList {

  val english  = enLang -> "English"
  val japanese = jaLang -> "日本語"

  val translated = Map(
    english,
    Lang("af", "ZA") -> "Afrikaans",
    Lang("ar", "SA") -> "العربية",
    Lang("be", "BY") -> "Беларуская",
    Lang("ca", "ES") -> "Català, valencià",
    Lang("cs", "CZ") -> "čeština",
    Lang("da", "DK") -> "Dansk",
    Lang("de", "DE") -> "Deutsch",
    Lang("el", "GR") -> "Ελληνικά",
    Lang("en", "US") -> "English (US)",
    Lang("es", "ES") -> "español",
    Lang("fa", "IR") -> "فارسی",
    Lang("fi", "FI") -> "suomen kieli",
    Lang("fr", "FR") -> "français",
    Lang("gl", "ES") -> "Galego",
    Lang("he", "IL") -> "עִבְרִית",
    Lang("hi", "IN") -> "हिन्दी, हिंदी",
    Lang("hu", "HU") -> "Magyar",
    Lang("id", "ID") -> "Bahasa Indonesia",
    Lang("it", "IT") -> "Italiano",
    japanese,
    Lang("ko", "KR") -> "한국어",
    Lang("lt", "LT") -> "lietuvių kalba",
    Lang("nb", "NO") -> "Norsk bokmål",
    Lang("nl", "NL") -> "Nederlands",
    Lang("pl", "PL") -> "polski",
    Lang("pt", "PT") -> "Português",
    Lang("pt", "BR") -> "Português (BR)",
    Lang("ro", "RO") -> "Română",
    Lang("ru", "RU") -> "русский язык",
    Lang("sr", "SP") -> "Српски језик",
    Lang("sv", "SE") -> "svenska",
    Lang("th", "TH") -> "ไทย",
    Lang("tl", "PH") -> "Tagalog",
    Lang("tr", "TR") -> "Türkçe",
    Lang("uk", "UA") -> "українська",
    Lang("vi", "VN") -> "Tiếng Việt",
    Lang("zh", "CN") -> "中文",
    Lang("zh", "TW") -> "繁體中文",
  )

  val untranslated = Map(
    Lang("as", "IN")  -> "অসমীয়া",
    Lang("az", "AZ")  -> "Azərbaycanca",
    Lang("bg", "BG")  -> "български език",
    Lang("bn", "BD")  -> "বাংলা",
    Lang("br", "FR")  -> "brezhoneg",
    Lang("bs", "BA")  -> "bosanski",
    Lang("cv", "CU")  -> "чӑваш чӗлхи",
    Lang("cy", "GB")  -> "Cymraeg",
    Lang("eo", "UY")  -> "Esperanto",
    Lang("et", "EE")  -> "eesti keel",
    Lang("eu", "ES")  -> "Euskara",
    Lang("fo", "FO")  -> "føroyskt",
    Lang("frp", "IT") -> "arpitan",
    Lang("fy", "NL")  -> "Frysk",
    Lang("ga", "IE")  -> "Gaeilge",
    Lang("gd", "GB")  -> "Gàidhlig",
    Lang("gu", "IN")  -> "ગુજરાતી",
    Lang("hr", "HR")  -> "hrvatski",
    Lang("hy", "AM")  -> "Հայերեն",
    Lang("ia", "IA")  -> "Interlingua",
    Lang("io", "EN")  -> "Ido",
    Lang("is", "IS")  -> "Íslenska",
    Lang("jbo", "EN") -> "lojban",
    Lang("jv", "ID")  -> "basa Jawa",
    Lang("ka", "GE")  -> "ქართული",
    Lang("kab", "DZ") -> "Taqvaylit",
    Lang("kk", "KZ")  -> "қазақша",
    Lang("kmr", "TR") -> "Kurdî (Kurmancî)",
    Lang("kn", "IN")  -> "ಕನ್ನಡ",
    Lang("ky", "KG")  -> "кыргызча",
    Lang("la", "LA")  -> "lingua Latina",
    Lang("lv", "LV")  -> "latviešu valoda",
    Lang("mg", "MG")  -> "fiteny malagasy",
    Lang("mk", "MK")  -> "македонски јази",
    Lang("ml", "IN")  -> "മലയാളം",
    Lang("mn", "MN")  -> "монгол",
    Lang("mr", "IN")  -> "मराठी",
    Lang("ne", "NP")  -> "नेपाली",
    Lang("nn", "NO")  -> "Norsk nynorsk",
    Lang("pi", "IN")  -> "पालि",
    Lang("ps", "AF")  -> "پښتو",
    Lang("sa", "IN")  -> "संस्कृत",
    Lang("sk", "SK")  -> "slovenčina",
    Lang("sl", "SI")  -> "slovenščina",
    Lang("sq", "AL")  -> "Shqip",
    Lang("sw", "KE")  -> "Kiswahili",
    Lang("ta", "IN")  -> "தமிழ்",
    Lang("tg", "TJ")  -> "тоҷикӣ",
    Lang("tk", "TM")  -> "Türkmençe",
    Lang("tp", "TP")  -> "toki pona",
    Lang("ur", "PK")  -> "اُردُو",
    Lang("uz", "UZ")  -> "oʻzbekcha",
    Lang("yo", "NG")  -> "Yorùbá",
    Lang("zu", "ZA")  -> "isiZulu",
  )

  lazy val allLangs: Map[Lang, String] = translated ++ untranslated

  lazy val allLangsSorted: List[(Lang, String)] = allLangs.toList.sortBy(_._1.code)

  // English and Japanese on top
  // Instead of "en-GB" and "en-US" we get only "en"
  lazy val allByLangCodesSorted: List[(String, String)] = {
    val top = List(english, japanese).map { case (l, n) => languageCode(l) -> n }
    // for a code shared by several langs (pt), prefer the lang it resolves to
    val byCode = allLangsSorted
      .groupBy { case (l, _) => languageCode(l) }
      .map { case (code, langs) =>
        val preferred = I18nLangPicker.byStr(code)
        code -> langs.find(lv => preferred contains lv._1).getOrElse(langs.head)._2
      }
    top ++ byCode.removedAll(top.map(_._1)).toList.sortBy(_._1)
  }

  lazy val translatedPopular: List[Lang] = {
    // 01/06/2023 based on db.user4.aggregate({$sortByCount:'$lang'}).toArray()
    // GB should be third, but let's have en together
    val langs =
      List(
        "en-US",
        "en-GB",
        "ja-JP",
        "ru-RU",
        "es-ES",
        "pt-BR",
        "fr-FR",
        "de-DE",
        "zh-CN",
        "vi-VN",
        "pl-PL",
        "it-IT",
        "tr-TR",
        "zh-TW",
        "nl-NL",
        "ko-KR",
        "cs-CZ",
        "pt-PT",
        "sv-SE",
        "hu-HU",
        "uk-UA",
        "fi-FI",
        "da-DK",
        "th-TH",
        "ar-SA",
        "nb-NO",
        "ro-RO",
        "ca-ES",
        "el-GR",
        "he-IL",
        "sr-SP",
        "id-ID",
        "be-BY",
        "af-ZA",
        "hi-IN",
        "tk-TM",
        "tl-PH",
        "fa-IR",
        "lt-LT",
      )
        .flatMap(Lang.get)
        .zipWithIndex
        .toMap
    translated.keys.toList.sortBy(l => langs.getOrElse(l, Int.MaxValue))
  }

  // based on https://crowdin.com/project/lishogi
  // at least 80%, en not included
  private val mostlyTranslated =
    Set(
      "be-BY",
      "zh-CN",
      "cs-CZ",
      "fr-FR",
      "de-DE",
      // "hi-IN",
      "it-IT",
      "ja-JP",
      "pl-PL",
      "pt-BR",
      "ru-RU",
      "es-ES",
      "tr-TR",
      "vi-VN",
    )

  sealed trait AlternativeLangs
  case object All                     extends AlternativeLangs
  case class Only(langs: Seq[String]) extends AlternativeLangs

  // no english, sorted by popularity
  lazy val translatedAlternativeHrefLangCodes: List[String] =
    translatedPopular.withFilter(l => mostlyTranslated.contains(l.code)).map(languageCode).take(15)

  def name(lang: Lang): String   = allLangs.getOrElse(lang, lang.code)
  def name(code: String): String = Lang.get(code).fold(code)(name)

  private lazy val nameByLangCode: Map[String, String] = allByLangCodesSorted.toMap

  def nameByStr(str: String): String =
    Lang
      .get(str)
      .flatMap(allLangs.get)
      .orElse(nameByLangCode.get(str))
      .orElse(I18nLangPicker.byStr(str).map(name))
      .getOrElse(str)

  lazy val translatedChoices: List[(String, String)] = translated.toList
    .map { case (l, name) =>
      l.code -> name
    }
    .sortBy(_._1)
}
