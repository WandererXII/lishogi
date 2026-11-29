package lila.i18n

import play.api.i18n.Lang
import play.api.mvc.RequestHeader

object I18nLangPicker {

  def apply(req: RequestHeader, userLang: Option[String] = None): Lang =
    userLang
      .orElse(req.session get "lang")
      .flatMap(Lang.get)
      .flatMap(findCloser)
      .orElse(bestFromRequestHeaders(req))
      .getOrElse(defaultLang)

  def bestFromRequestHeaders(req: RequestHeader): Option[Lang] = {
    req.acceptLanguages.foldLeft(none[Lang]) {
      case (None, lang) => findCloser(lang)
      case (found, _)   => found
    }
  }

  def allFromRequestHeaders(req: RequestHeader): List[Lang] =
    req.acceptLanguages.flatMap(findCloser).distinct.toList

  def byStr(str: String): Option[Lang] =
    Lang get str flatMap findCloser

  def sortFor(langs: List[Lang], req: RequestHeader): List[Lang] = {
    val mine = allFromRequestHeaders(req).zipWithIndex.toMap
    langs.sortBy { mine.getOrElse(_, Int.MaxValue) }
  }

  // explicit choice for languages with several supported variants,
  // the rest is deterministic (first by code wins)
  private val preferredByLanguage: Map[String, Lang] = Map(
    "en" -> enLang,
    "pt" -> Lang("pt", "BR"),
  )

  private val defaultByLanguage: Map[String, Lang] =
    LangList.translated.keys.toList
      .sortBy(_.code)
      .foldLeft(Map.empty[String, Lang]) { case (acc, lang) =>
        if (acc contains lang.language) acc else acc + (lang.language -> lang)
      } ++ preferredByLanguage

  // languages without own translations mapped to a close supported language
  private val languageAliases: Map[String, Lang] = Map(
    "no" -> Lang("nb", "NO"),
    "nn" -> Lang("nb", "NO"),
  )

  def findCloser(to: Lang): Option[Lang] =
    if (LangList.translated.keySet contains to) Some(to)
    else if (to.language == "zh") {
      if (List("TW", "HK", "MO").contains(to.country) || to.script == "Hant") Lang.get("zh-TW")
      else Lang.get("zh-CN")
    } else languageAliases.get(to.language) orElse defaultByLanguage.get(to.language)

  def byQuery(code: String): Option[Lang] = byStr(code)

}
