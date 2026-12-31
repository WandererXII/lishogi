package lila.pref

import play.api.libs.json._

import org.specs2.mutable.Specification

class PrefFormTest extends Specification {

  private val current =
    Pref.default.copy(zen = Pref.Zen.YES, studyInvite = Pref.StudyInvite.NEVER, follow = false)

  private def change(data: (String, String)*): Either[String, Pref] =
    PrefForm.changeOf(data.toMap).map(_(current))

  // the json has every preference, flattened to what a form would send
  private def dataOf(pref: Pref): Map[String, String] =
    JsonView.prefJsonWriter
      .writes(pref)
      .value
      .collect {
        case (key, JsNumber(v))  => key -> v.toString
        case (key, JsBoolean(v)) => key -> (if (v) "1" else "0")
        case (key, JsString(v))  => key -> v
      }
      .toMap - "background"

  "a preference change" should {
    "accept any single preference and keep the others" in {
      dataOf(Pref.default).toList.map { case (key, value) =>
        change(key -> value).map(p => dataOf(p) - key) must beRight(dataOf(current) - key)
        change(key -> value).map(p => dataOf(p)(key)) must beRight(value)
      }
      change("takeback" -> "2") must beRight(current.copy(takeback = Pref.Takeback.CASUAL))
    }
    "accept all of them at once" in {
      change(dataOf(Pref.default).toSeq: _*).map(dataOf) must beRight(dataOf(Pref.default))
    }
    "accept both ways to write a boolean" in {
      change("follow" -> "true") must beRight(current.copy(follow = true))
      change("follow" -> "1") must beRight(current.copy(follow = true))
      change("zen" -> "false") must beRight(current.copy(zen = Pref.Zen.NO))
    }
    "ignore unknown keys next to a known one" in {
      change("follow" -> "1", "nope" -> "1") must beRight(current.copy(follow = true))
    }
    "refuse only unknown keys, or nothing" in {
      change("nope" -> "1") must beLeft
      change() must beLeft
    }
    "refuse invalid values and name them" in {
      change("zen" -> "2") must beLeft("Invalid value for zen")
      change("coords" -> "") must beLeft("Invalid value for coords")
      change("pieceSet" -> "nope") must beLeft("Invalid value for pieceSet")
      change("follow" -> "1", "coords" -> "9", "animation" -> "x") must beLeft(
        "Invalid value for animation, coords",
      )
    }
  }
}
