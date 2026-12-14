package lila.analyse

import org.specs2.mutable._

import lila.tree.Eval
import lila.tree.Eval._

final class AdviceCommentTest extends Specification {

  private val now = org.joda.time.DateTime.now
  private val en  = lila.i18n.defaultLang

  private def ana(infos: List[Info]) =
    Analysis("abcdefgh", None, Set.empty, infos, 0, None, None, now)

  private def cp(c: Int)   = Eval(Some(Cp(c)), None, None)
  private def mate(m: Int) = Eval(None, Some(Mate(m)), None)

  "makeComment" should {
    "keep the template format" in {
      val a = ana(List(Info(1, cp(0)), Info(2, cp(2000), List("3c3d"))))
      a.advices.map(_.makeComment) must_== List(
        "i18n{blunder;}i18n{dotSymbol;} i18n{bestMoveWasX;[usi:1.3c3d]}",
      )
    }
  }

  "renderComment" should {
    "cp advice, promotions, drops" in {
      def render(judgement: String, usi: String) =
        Advice.renderComment(s"i18n{$judgement;}i18n{dotSymbol;} i18n{bestMoveWasX;[usi:$usi]}")(en)
      render("blunder", "24.7g7f") must_== "Blunder. Best move was 7g7f"
      render("mistake", "113.2b3c+") must_== "Mistake. Best move was 2b3c+"
      render("inaccuracy", "5.P*5e") must_== "Inaccuracy. Best move was P*5e"
    }
    "mate advice from analysis" in {
      val a = ana(List(Info(1, cp(0)), Info(2, mate(3)), Info(3, mate(-2), List("7g7f"))))
      a.advices.map(a => Advice.renderComment(a.makeComment)(en)) must_== List(
        "Lost forced checkmate sequence. Best move was 7g7f",
      )
    }
    "no tokens left in JsonView.moves" in {
      val a    = ana(List(Info(1, cp(0)), Info(2, cp(2000), List("3c3d"))))
      val json = JsonView.moves(a).toString
      json must contain("Blunder. Best move was 3c3d")
      json must not(contain("i18n{"))
      json must not(contain("[usi:"))
    }
    "unknown keys and plain text untouched" in {
      Advice.renderComment("hello i18n{foo;bar} [usi:x]")(en) must_== "hello i18n{foo;bar} [usi:x]"
    }
  }
}
