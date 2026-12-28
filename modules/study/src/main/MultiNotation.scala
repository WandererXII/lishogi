package lila.study

case class MultiNotation(value: List[String]) extends AnyVal

object MultiNotation {

  // KIF records start with a header line containing ':', CSA records with PI/P1
  private[this] val splitPat = """\n\n(?=(?:[^変化\r\n]*:)|PI|P1)""".r.pattern
  def split(str: String, max: Int) =
    MultiNotation {
      splitPat.split(str.replaceIf('\r', "").replaceIf('：', ':'), max + 1).take(max).toList
    }
}
