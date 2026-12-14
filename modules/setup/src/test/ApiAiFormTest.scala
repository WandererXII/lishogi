package lila.setup

import org.specs2.mutable.Specification

import lila.lobby.Color

class ApiAiFormTest extends Specification {

  private def user(id: String, bot: Boolean = false) =
    lila.user.User(
      id = id,
      username = id,
      perfs = lila.user.Perfs.default,
      count = lila.user.Count.default,
      enabled = true,
      roles = Nil,
      title = bot option lila.user.Title.BOT,
      playTime = None,
      createdAt = org.joda.time.DateTime.now,
      seenAt = None,
      kid = false,
      lang = None,
      plan = lila.user.Plan.empty,
    )

  private val bot   = user("somebot", bot = true)
  private val human = user("somehuman")
  private val forms = new FormFactory

  private def bindAs(me: lila.user.User, level: Int) =
    forms.api.ai(me).bind(Map("level" -> level.toString))
  private def bind(fields: (String, String)*) =
    forms.api.ai(human).bind(Map("level" -> "3") ++ fields.toMap)

  private def clock(variant: String, limit: Int, byoyomi: Int = 0, periods: Int = 0) =
    bind(
      "variant"         -> variant,
      "clock.limit"     -> limit.toString,
      "clock.increment" -> "0",
      "clock.byoyomi"   -> byoyomi.toString,
      "clock.periods"   -> periods.toString,
    )

  // standard position without gote's king
  private val kingless = "lnsg1gsnl/1r5b1/ppppppppp/9/9/9/PPPPPPPPP/1B5R1/LNSGKGSNL b - 1"
  private val validSfen =
    "lnsgkgsnl/1r5b1/ppppppppp/9/9/9/PPPPPPPPP/1B5R1/LNSGKGSNL b - 1"

  "level" should {
    "refuse level 10 for a bot" in {
      bot.isBot must beTrue
      bindAs(bot, 10).hasErrors must beTrue
    }
    "accept levels 1 to 9 for a bot" in {
      (1 to 9).map(l => bindAs(bot, l).hasErrors) must contain(beFalse).forall
    }
    "accept level 10 for a non-bot" in {
      bindAs(human, 10).hasErrors must beFalse
    }
  }

  "variants" should {
    "refuse chushogi and annanshogi" in {
      bind("variant" -> "chushogi").hasErrors must beTrue
      bind("variant" -> "annanshogi").hasErrors must beTrue
    }
    "accept the five AI variants" in {
      List("standard", "minishogi", "kyotoshogi", "checkshogi", "dobutsu")
        .filter(v => bind("variant" -> v).hasErrors) must beEmpty
    }
  }

  "positions" should {
    "refuse a kingless position" in {
      bind("sfen" -> kingless).errors.map(_.message) must contain("invalidSfen")
    }
    "accept a normal position" in {
      bind("sfen" -> validSfen).hasErrors must beFalse
    }
  }

  "variant time control" should {
    "refuse minishogi with 15s and nothing else" in {
      clock("minishogi", 15).hasErrors must beTrue
    }
    "accept standard with 15s" in {
      clock("standard", 15).hasErrors must beFalse
    }
    "accept minishogi with 15s + 10s byoyomi, and with 60s" in {
      clock("minishogi", 15, byoyomi = 10, periods = 1).hasErrors must beFalse
      clock("minishogi", 60).hasErrors must beFalse
    }
    "accept minishogi correspondence and unlimited" in {
      bind("variant" -> "minishogi", "days" -> "3").hasErrors must beFalse
      bind("variant" -> "minishogi").hasErrors must beFalse
    }
  }

  "web AI time rule" should {
    def cfg(tm: TimeMode) = AiConfig(
      variant = shogi.variant.Minishogi,
      timeMode = tm,
      time = 0.5,
      increment = 0,
      byoyomi = 0,
      periods = 1,
      days = 2,
      level = 3,
      color = Color.Random,
    )
    "allow correspondence and unlimited with short hidden clock values" in {
      cfg(TimeMode.Correspondence).timeControlNonStandard must beTrue
      cfg(TimeMode.Unlimited).timeControlNonStandard must beTrue
    }
    "still refuse the short real-time clock" in {
      cfg(TimeMode.RealTime).timeControlNonStandard must beFalse
    }
  }
}
