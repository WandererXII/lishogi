package lila.oauth

import org.specs2.mutable.Specification

import lila.common.Bearer

class TokenRandomnessTest extends Specification {
  "tokens" should {
    "keep format" in {
      Bearer.random().secret must beMatching("lio_[0-9a-zA-Z]{32}")
      Bearer.randomPersonal().secret must beMatching("lip_[0-9a-zA-Z]{20}")
      Protocol.AuthorizationCode.random().secret must beMatching("liu_[0-9a-zA-Z]{32}")
    }
  }
}
