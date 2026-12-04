package lila.shutup

import lila.common.constants.bannedYoutubeIds

object Analyser {

  def apply(raw: String) = {
    val lower = raw.toLowerCase
    TextAnalysis(
      lower,
      (
        latinBigRegex.findAllMatchIn(latinify(lower)).toList :::
          nonLatinBigRegex.findAllMatchIn(lower).toList
      ).map(_.toString),
    )
  }

  private def latinify(text: String): String =
    text map {
      case 'е' => 'e'
      case 'а' => 'a'
      case 'у' => 'y'
      case 'х' => 'x'
      case 'к' => 'k'
      case 'н' => 'h'
      case 'о' => 'o'
      case c   => c
    }

  private def latinWordsRegexes =
    Dictionary.en.map { word =>
      word + (if (word endsWith "e") "" else "e?+") + "[ds]?+"
    } ++
      Dictionary.es ++
      Dictionary.hi ++
      Dictionary.fr ++
      Dictionary.de ++
      Dictionary.tr ++
      Dictionary.it ++
      bannedYoutubeIds

  // \b is ASCII-only without (?U), so non-ASCII letters (ı ç é ã) would count as word bounds
  // other scripts (cyrillic, japanese) still act as bounds, like before
  private val latinWordChar = """[\p{IsLatin}\p{M}\p{N}_]"""

  private val latinBigRegex = {
    s"""(?i)(?<!$latinWordChar)""" +
      latinWordsRegexes.mkString("(", "|", ")") +
      s"""(?!$latinWordChar)"""
  }.r

  // unicode compatible bounds
  // https://shiba1014.medium.com/regex-word-boundaries-with-unicode-207794f6e7ed
  private object bounds {
    // \s is ASCII-only without (?U), \p{Z} adds unicode spaces like the ideographic space U+3000
    private val chars       = """\s\p{Z},.:;"'\?!()、。，．・＋：；？！「」『』【】（）…‥～〜ｗ"""
    val pre                 = s"""(?<=[$chars]|^)"""
    val post                = s"""(?=[$chars]|$$)"""
    def wrap(regex: String) = pre + regex + post
  }

  private val nonLatinBigRegex = {
    """(?iu)""" + bounds.wrap(
      (Dictionary.ru ++ Dictionary.ja).mkString("(", "|", ")").replace("(", "(?:"),
    )
  }.r

}
