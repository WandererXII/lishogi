package lila.pref

import play.api.test.FakeRequest

import org.specs2.mutable.Specification

class RequestPrefTest extends Specification {

  "RequestPref.fromRequest" should {
    "ignore query bgImg and invalid values" in {
      val req = FakeRequest(
        "GET",
        "/?bg=transp&bgImg=https://example.org/x.png&theme=nope&notation=99&thickGrid=7&pieceSet=nope",
      )
      val p = RequestPref.fromRequest(req, languageNotation = false)
      p.background must_== "transp"
      p.bgImg must beNone
      p.copy(background = Pref.default.background) must_== Pref.default
    }
    "fall back to default for bad bg" in {
      RequestPref.fromRequest(
        FakeRequest("GET", "/?bg=x-new"),
        languageNotation = false,
      ) must_== Pref.default
    }
    "accept valid values incl. embed pieceSet and session bgImg" in {
      val req =
        FakeRequest("GET", "/?bg=light&theme=wood&pieceSet=Ryoko_1Kanji&notation=2&thickGrid=1")
          .withSession("bgImg" -> "https://example.org/a.png")
      val p = RequestPref.fromRequest(req, languageNotation = false)
      (p.background, p.pieceSet, p.notation, p.thickGrid, p.bgImg) must_==
        (("light", "ryoko_1kanji", 2, 1, Some("https://example.org/a.png")))
    }
    "reject invalid session bgImg" in {
      val req = FakeRequest("GET", "/").withSession("bgImg" -> "http://x.org/a.png")
      RequestPref.fromRequest(req, languageNotation = false).bgImg must beNone
    }
  }

  "mixed-case set keys" should {
    "be canonicalized from query and session" in {
      val req = FakeRequest("GET", "/?pieceSet=Kanji_Light").withSession("soundSet" -> "Chess")
      val p   = RequestPref.fromRequest(req, languageNotation = false)
      (p.pieceSet, p.soundSet) must_== (("kanji_light", "chess"))
    }
    "be canonicalized by the /pref/:name forms" in {
      PrefForm.pieceSet.bind(Map("set" -> "Kanji_Light")).value must beSome("kanji_light")
      PrefForm.clockSoundSet.bind(Map("set" -> "SYSTEM")).value must beSome("system")
      PrefForm.pieceSet.bind(Map("set" -> "nope")).hasErrors must beTrue
      Pref.default.set(
        "pieceSet",
        PrefForm.pieceSet.bind(Map("set" -> "Kanji_Light")).get,
      ) must beSome
    }
  }

  "studyInvite missing from the pref form" should {
    "keep the current value" in {
      val cur  = Pref.default.copy(studyInvite = Pref.StudyInvite.NEVER)
      val f    = PrefForm.pref.fill(PrefForm.PrefData(cur))
      val data = f.data - "studyInvite"
      PrefForm.pref.bind(data).value.map(_(cur).studyInvite) must beSome(Pref.StudyInvite.NEVER)
    }
  }

  "JsonView" should {
    "include studyInvite and resizeHandle" in {
      val js =
        JsonView.prefJsonWriter.writes(Pref.default.copy(studyInvite = Pref.StudyInvite.NEVER))
      (js \ "studyInvite").as[Int] must_== Pref.StudyInvite.NEVER
      (js \ "resizeHandle").as[Int] must_== Pref.default.resizeHandle
    }
  }

  "light-new" should {
    "be light" in {
      Pref.default.copy(background = "light-new").isLightBackground must beTrue
      Pref.default.copy(background = "dark-new").isLightBackground must beFalse
    }
  }
}
