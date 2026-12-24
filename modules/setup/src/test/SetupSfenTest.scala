package lila.setup

import play.api.data.Form

import org.specs2.mutable.Specification

import shogi.format.forsyth.Sfen
import shogi.variant._

import lila.user.UserContext

class SetupSfenTest extends Specification {

  private val human = lila.user.User(
    id = "somehuman",
    username = "somehuman",
    perfs = lila.user.Perfs.default,
    count = lila.user.Count.default,
    enabled = true,
    roles = Nil,
    title = None,
    playTime = None,
    createdAt = org.joda.time.DateTime.now,
    seenAt = None,
    kid = false,
    lang = None,
    plan = lila.user.Plan.empty,
  )
  private val forms = new FormFactory
  private val ctx: UserContext =
    UserContext(play.api.test.FakeRequest(), human.some, None, lila.i18n.defaultLang)

  private val web = Map(
    "timeMode"  -> "1",
    "time"      -> "5",
    "increment" -> "0",
    "byoyomi"   -> "10",
    "periods"   -> "1",
    "days"      -> "2",
    "color"     -> "sente",
  )

  private def value[A](form: Form[A], data: Map[String, String])(f: A => Option[Sfen]) =
    form.bind(data).value.flatMap(f).map(_.value)

  private def all(variant: Variant, sfen: String): List[Option[String]] = {
    val s   = Map("sfen" -> sfen)
    val id  = Map("variant" -> variant.id.toString)
    val key = Map("variant" -> variant.key)
    List(
      value(forms.friend(ctx), web ++ s ++ id + ("mode" -> "0"))(_.sfen),
      value(forms.api.user(human), s ++ key + ("rated" -> "false"))(_.sfen),
      value(forms.api.open, s ++ key + ("rated" -> "false"))(_.sfen),
    ) ::: Config.aiVariants
      .contains(variant.id)
      .??(
        List(
          value(forms.ai(ctx), web ++ s ++ id + ("level" -> "3"))(_.sfen),
          value(forms.api.ai(human), s ++ key + ("level" -> "3"))(_.sfen),
        ),
      )
  }

  private val custom = "4k4/9/9/9/9/9/9/9/4K4 b R2b 5"

  "custom sfen" should {
    "be stored without anything after the position" in {
      foreach(
        List(
          s"$custom\nquit",
          s"$custom moves 7g7f",
          s"$custom\r\nsetoption name USI_Hash value 1",
          s"  $custom ${"x" * 100000}",
          custom.replace(" ", "\n"),
          custom.replace(" ", "_"),
        ),
      ) { sfen =>
        all(Standard, sfen).flatten.distinct must beOneOf(Nil, List(custom))
      }
    }
    "be stored as it is when normal" in {
      all(Standard, custom).distinct must_== List(custom.some)
      all(Minishogi, "4k/5/5/5/K4 w G 1").distinct must_== List("4k/5/5/5/K4 w G 1".some)
    }
    "still allow every handicap" in {
      foreach(shogi.Handicap.allByVariant.toList.filter(v => Config.variants.contains(v._1.id))) {
        case (variant, handicaps) =>
          foreach(handicaps) { h =>
            all(variant, h.sfen.value).distinct must_== List(h.sfen.value.some)
          }
      }
    }
    "be the initial position when only written differently" in {
      foreach(Config.variants.flatMap(Variant(_))) { v =>
        all(v, v.initialSfen.value + " ").flatten.distinct must_== List(v.initialSfen.value)
        all(v, v.initialSfen.truncate.value).flatten.distinct must_== List(v.initialSfen.value)
      }
    }
    "still be refused when invalid" in {
      all(Standard, "4k4/9 b - 1").flatten must beEmpty
    }
  }
}
