package lila.setup

import org.specs2.mutable.Specification
import reactivemongo.api.bson._

import lila.rating.Perf.AiLevels

class AiLevelsVariantsTest extends Specification {

  "AiLevels" should {
    "track every AI variant, with a BSON field named variant.key" in {
      Config.aiVariants.map(id => shogi.variant.Variant(id).get) must contain {
        (v: shogi.variant.Variant) =>
          AiLevels.tracks(v) must beTrue
          val doc   = BSONDocument(v.key -> 7)
          val level = lila.rating.Perf.aiLevelsBSONHandler.readTry(doc).get
          level(v) must beSome(7)
      }.forall
    }
    "not track other variants" in {
      AiLevels.tracks(shogi.variant.Chushogi) must beFalse
      AiLevels.tracks(shogi.variant.Annanshogi) must beFalse
    }
    "round trip" in {
      val l = AiLevels.default.copy(checkshogi = Some(3), dobutsu = Some(8))
      val h = lila.rating.Perf.aiLevelsBSONHandler
      h.readTry(h.writeTry(l).get).get must_== l
    }
  }
}
