package lila.rating

import org.specs2.mutable.Specification

class RatingRangeTest extends Specification {

  "RatingRange.apply" should {
    "keep ranges inside the global bounds" in {
      RatingRange("400-4000") must beSome(RatingRange(400, 4000))
      RatingRange("1500-1800") must beSome(RatingRange(1500, 1800))
    }
    "clamp bounds outside 400-4000" in {
      RatingRange("0-99999") must beSome(RatingRange.default)
      RatingRange("300-1100") must beSome(RatingRange(400, 1100))
      RatingRange("3300-4300") must beSome(RatingRange(3300, 4000))
    }
    "reject ranges entirely outside the bounds" in {
      RatingRange("4100-4200") must beNone
      RatingRange("1-2") must beNone
      RatingRange.valid("4100-4200") must beFalse
    }
    "reject malformed or inverted ranges" in {
      RatingRange("1800-1500") must beNone
      RatingRange("abc") must beNone
      RatingRange("1500") must beNone
    }
    "build a range from deltas around a rating" in {
      RatingRange(2000, "500-300") must beSome(RatingRange(1500, 2300))
      RatingRange(600, "500-500") must beSome(RatingRange(400, 1100))
      RatingRange(2000, "500") must beNone
      RatingRange(2000, "x") must beNone
    }
    "treat a clamped-to-default range as default" in {
      RatingRange.noneIfDefault("0-99999") must beNone
      RatingRange.noneIfDefault("1500-1800") must beSome(RatingRange(1500, 1800))
    }
  }

  "RatingRange.contains" should {
    "still treat global bounds as unbounded" in {
      RatingRange.default.contains(100) must beTrue
      RatingRange.default.contains(5000) must beTrue
      RatingRange(1500, 1800).contains(1400) must beFalse
      RatingRange(1500, 1800).contains(1600) must beTrue
      RatingRange(400, 1800).contains(300) must beTrue
    }
  }
}
