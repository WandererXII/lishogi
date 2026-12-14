package lila.coach

import org.joda.time.DateTime
import org.specs2.mutable.Specification

class CoachProfileFormTest extends Specification {

  val coach = Coach(
    _id = Coach.Id("bob"),
    listed = Coach.Listed(false),
    available = Coach.Available(true),
    approved = Coach.Approved(true),
    profile = CoachProfile(),
    picturePath = None,
    user = Coach.User(1500, DateTime.now),
    languages = List("ja-JP"),
    createdAt = DateTime.now,
    updatedAt = DateTime.now,
  )

  val okLangs = """[{"value":"English","code":"en-US"}]"""
  def base    = Map("listed" -> "true", "available" -> "true", "languages" -> okLangs)
  def bind(m: Map[String, String])    = CoachProfileForm.edit(coach).bind(m)
  def errKeys(m: Map[String, String]) = bind(m).errors.map(e => e.key -> e.message)

  "coach profile form" should {
    "accept a valid submission" in {
      val f = bind(base)
      f.errors must beEmpty
      f.get.languages must_== List("en-US")
    }
    "languages: unknown dropped, distinct, max 10" in {
      val many = (List("ja-JP", "xx-YY", "ja-JP") ++ List.fill(10)("en-US") :+ "fr-FR")
        .map(c => s"""{"value":"x","code":"$c"}""")
        .mkString("[", ",", "]")
      bind(base + ("languages" -> many)).get.languages must_== List("ja-JP", "en-US")
    }
    "filled form holds Tagify JSON of the stored languages" in {
      CoachProfileForm.edit(coach)("languages").value must_== Some(
        """[{"value":"日本語","code":"ja-JP"}]""",
      )
    }
    "re-rendered form keeps the submitted languages" in {
      bind(base + ("profile.headline" -> "abcd"))("languages").value must_== Some(okLangs)
    }
    "reject non-JSON languages without throwing" in {
      errKeys(base + ("languages" -> "English")) must_== List("languages" -> "error.required")
    }
    "reject JSON of the wrong shape or with no known language" in {
      errKeys(base + ("languages" -> """{"a":1}""")) must_== List("languages" -> "error.required")
      errKeys(base + ("languages" -> """[{"code":"xx-YY"}]""")) must_== List(
        "languages" -> "error.required",
      )
      errKeys(base + ("languages" -> "")) must_== List("languages" -> "error.required")
    }
    "headline min is 5" in {
      errKeys(base + ("profile.headline" -> "abcd")).map(_._1) must_== List("profile.headline")
      bind(base + ("profile.headline" -> "abcde")).errors must beEmpty
    }
    "reject a bad youtube channel, accept a good one" in {
      errKeys(base + ("profile.youtubeChannel" -> "javascript:alert(1)")) must_== List(
        "profile.youtubeChannel" -> "coach:youtubeChannelUrlInvalid",
      )
      errKeys(base + ("profile.youtubeChannel" -> "https://www.youtube.com/@someone")) must beEmpty
    }
    "length limits" in {
      val long = "x" * 20001
      errKeys(base + ("profile.description" -> long)) must_== List(
        "profile.description" -> "error.maxLength",
      )
      bind(base + ("profile.description" -> "x" * 20000)).errors must beEmpty
      errKeys(base + ("profile.youtubeVideos" -> "y" * 2001)).map(_._1) must_== List(
        "profile.youtubeVideos",
      )
      errKeys(base + ("profile.publicStudies" -> "y" * 2001)).map(_._1) must_== List(
        "profile.publicStudies",
      )
      errKeys(base + ("profile.youtubeChannel" -> ("https://www.youtube.com/" + "y" * 277)))
        .map(_._1) must_== List(
        "profile.youtubeChannel",
      )
      errKeys(base + ("picturePath" -> "y" * 301)).map(_._1) must_== List("picturePath")
    }
  }
}
