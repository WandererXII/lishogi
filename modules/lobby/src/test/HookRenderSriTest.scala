package lila.lobby

import org.joda.time.DateTime
import org.specs2.mutable.Specification

import lila.socket.Socket.Sri

class HookRenderSriTest extends Specification {

  private val hook = Hook(
    id = "abcdefgh",
    sri = Sri("owner-sri"),
    sid = None,
    variant = 1,
    handicap = None,
    clock = lila.game.clock.Clock.Config(180, 0, 0, 1),
    mode = 0,
    color = "random",
    user = None,
    ratingRange = "",
    createdAt = DateTime.now,
    boardApi = false,
  )

  "Hook render" should {
    "omit the SRI for everyone else" in {
      (hook.render \ "sri").toOption must beNone
      hook.renderFor(Sri("other")) must_== hook.render
    }
    "include the SRI for the owner socket" in {
      (hook.renderFor(Sri("owner-sri")) \ "sri").asOpt[String] must beSome("owner-sri")
    }
  }
}
