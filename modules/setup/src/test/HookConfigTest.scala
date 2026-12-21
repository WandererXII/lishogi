package lila.setup

import org.specs2.mutable.Specification

import shogi.Gote
import shogi.Handicap
import shogi.Mode
import shogi.Position
import shogi.format.forsyth.Sfen
import shogi.variant.Minishogi
import shogi.variant.Standard

import lila.lobby.Color
import lila.lobby.Hook
import lila.rating.RatingRange
import lila.socket.Socket.Sri

class HookConfigTest extends Specification {

  private def mkUser(id: String, perfs: lila.user.Perfs = lila.user.Perfs.default) =
    lila.user.User(
      id = id,
      username = id,
      perfs = perfs,
      count = lila.user.Count.default,
      enabled = true,
      roles = Nil,
      playTime = None,
      createdAt = org.joda.time.DateTime.now,
      seenAt = None,
      kid = false,
      lang = None,
      plan = lila.user.Plan.empty,
    )

  private val user = mkUser("u1")
  // 1200 in real time, 2000 in minishogi
  private val ratedUser = {
    val perfs = lila.user.Perfs.default
    mkUser(
      "u1",
      perfs.copy(
        realTime = perfs.realTime.copy(glicko = perfs.realTime.glicko.copy(rating = 1200)),
        minishogi = perfs.minishogi.copy(glicko = perfs.minishogi.glicko.copy(rating = 2000)),
      ),
    )
  }
  private val minishogiHook = HookConfig.default.copy(variant = Minishogi)

  private val bishop = Handicap.allByVariant(Standard).find(_.english == "Bishop").get.sfen
  // same handicap, other move number
  private val bishopAlt = Sfen(bishop.value.replace(" 1", " 7"))

  private def config(handicap: Option[Sfen], timeMode: TimeMode = TimeMode.RealTime) =
    HookConfig.default.copy(
      handicap = handicap,
      timeMode = timeMode,
      mode = Mode.Rated,
      color = Color.Sente,
    )

  private def hookColor(c: HookConfig): String =
    c.hook(Sri("s"), user.some, Option.empty[String], Set.empty) match {
      case Left(h)        => h.color
      case Right(Some(s)) => s.color
      case Right(None)    => "none"
    }
  private val rated = HookConfig.default.copy(mode = Mode.Rated, color = Color.Sente)

  "handicap validation" should {
    "accept only known handicaps of the variant" in {
      config(bishop.some).validHandicap must beTrue
      config(bishopAlt.some).validHandicap must beTrue
      config(None).validHandicap must beTrue
      config(Standard.initialSfen.some).validHandicap must beFalse
      config(Sfen("garbage").some).validHandicap must beFalse
      config(bishop.some).copy(variant = Minishogi).validHandicap must beFalse
    }
    "reject a bad handicap on the board API form" in {
      val form = new FormFactory().boardApiHook
      val base = Map("time" -> "10", "increment" -> "0", "byoyomi" -> "0", "periods" -> "0")
      form.bind(base + ("handicap" -> "garbage")).hasErrors must beTrue
      form.bind(base + ("handicap" -> bishop.value) + ("color" -> "gote")).hasErrors must beFalse
      form.bind(base + ("handicap" -> bishop.value)).hasErrors must beTrue // random colour
      form.bind(base + ("handicap" -> bishop.value) + ("color" -> "random")).hasErrors must beTrue
      form.bind(base).hasErrors must beFalse
    }
  }

  "handicap hooks" should {
    "store the canonical handicap, be casual, start from the handicap position" in {
      config(bishopAlt.some).hook(Sri("s1"), None, None, Set.empty) match {
        case Left(hook) =>
          hook.handicap must_== bishop.value.some
          hook.realMode must_== Mode.Casual
          hook.handicapSfen must_== bishop.some
          Position(hook.handicapSfen, hook.realVariant).color must_== Gote
        case _ => ko("expected a hook")
      }
    }
    "keep rated without a handicap" in {
      config(None).hook(Sri("s1"), None, None, Set.empty) match {
        case Left(hook) => hook.realMode must_== Mode.Rated
        case _          => ko("expected a hook")
      }
    }
    "match only equal handicaps" in {
      def hook(h: Option[Sfen], u: String) =
        Hook.make(
          Sri(u),
          Standard,
          h.map(_.value),
          lila.game.clock.Clock.Config(300, 0, 0, 0),
          Mode.Casual,
          "random",
          None,
          None,
          RatingRange.default,
          Set.empty,
        )
      hook(bishop.some, "a") compatibleWith hook(bishop.some, "b") must beTrue
      hook(bishop.some, "a") compatibleWith hook(None, "b") must beFalse
    }
  }

  "handicap seeks" should {
    "be casual and match only equal handicaps" in {
      def seek(h: Option[Sfen], id: String) =
        config(h, TimeMode.Correspondence)
          .hook(Sri("s1"), user.copy(id = id, username = id).some, None, Set.empty) match {
          case Right(Some(s)) => s
          case _              => sys error "expected a seek"
        }
      val s1 = seek(bishop.some, "a")
      s1.realMode must_== Mode.Casual
      s1.handicapSfen must_== bishop.some
      s1 compatibleWith seek(bishopAlt.some, "b") must beFalse // colors sente/sente
      seek(None, "a").realMode must_== Mode.Rated
      val gote = config(bishop.some, TimeMode.Correspondence).copy(color = Color.Gote)
      gote.hook(Sri("s1"), user.copy(id = "b").some, None, Set.empty) match {
        case Right(Some(s2)) =>
          (s1 compatibleWith s2) must beTrue
          (s1 compatibleWith seek(None, "c").copy(color = "gote")) must beFalse
        case _ => ko("expected a seek")
      }
    }
  }

  "rated hooks" should {
    "get a random colour" in {
      hookColor(rated) must_== "random"
      hookColor(rated.copy(color = Color.Gote)) must_== "random"
    }
    "rated seeks get a random colour" in {
      hookColor(rated.copy(timeMode = TimeMode.Correspondence, days = 2)) must_== "random"
    }
    "board API rated seek with a colour gets a random colour" in {
      val form = new FormFactory().boardApiHook
      val bound = form.bind(
        Map(
          "time"      -> "20",
          "increment" -> "0",
          "byoyomi"   -> "0",
          "periods"   -> "0",
          "rated"     -> "true",
          "color"     -> "sente",
        ),
      )
      bound.value.map(hookColor) must beSome("random")
    }
  }

  "casual and handicap hooks" should {
    "keep the chosen colour" in {
      hookColor(rated.copy(mode = Mode.Casual)) must_== "sente"
      hookColor(rated.copy(handicap = bishop.some, color = Color.Gote)) must_== "gote"
      hookColor(
        rated.copy(mode = Mode.Casual, timeMode = TimeMode.Correspondence, days = 2),
      ) must_== "sente"
    }
  }

  "withRatingRange" should {
    "centre the range on the rating in the hook's perf" in {
      val c =
        minishogiHook.withRatingRange(ratedUser.some, "500-300".some).withinLimits(ratedUser.some)
      c.ratingRange.toString must_== "1500-2300"
    }
    "keep the default range for anonymous users or bad input" in {
      minishogiHook
        .withRatingRange(None, "500-500".some)
        .ratingRange must_== lila.rating.RatingRange.default
      minishogiHook
        .withRatingRange(ratedUser.some, None)
        .ratingRange must_== lila.rating.RatingRange.default
      minishogiHook
        .withRatingRange(ratedUser.some, "x".some)
        .ratingRange must_== lila.rating.RatingRange.default
    }
  }
}
