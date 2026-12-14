package lila.importer

import org.specs2.mutable.Specification

import shogi.Gote
import shogi.Sente
import shogi.Status

class ImportStatusNameTest extends Specification {

  private def kif(term: String, header: String = "") =
    ImportData(
      s"${header}手合割：平手\n手数----指手---------消費時間--\n1 ７六歩(77)\n2 ３四歩(33)\n3 $term",
      None,
    ).preprocess(None).toOption.get.game.sloppy

  private def csa(term: String) =
    ImportData(s"PI\n+\n+7776FU\n-3334FU\n%$term", None).preprocess(None).toOption.get.game.sloppy

  private def result(g: lila.game.Game) = (g.status, g.winnerColor)

  "termination statuses" should {
    "jishogi is a draw" in {
      result(kif("持将棋")) must_== ((Status.Draw, None))
      result(csa("JISHOGI")) must_== ((Status.Draw, None))
    }
    "sennichite stays repetition" in {
      kif("千日手").status must_== Status.Repetition
      csa("SENNICHITE").status must_== Status.Repetition
    }
    "illegal moves" in {
      result(kif("反則負け")) must_== ((Status.IllegalMove, Some(Gote)))
      result(kif("反則勝ち")) must_== ((Status.IllegalMove, Some(Sente)))
      csa("ILLEGAL_MOVE").status must_== Status.IllegalMove
      result(csa("+ILLEGAL_ACTION")) must_== ((Status.IllegalMove, Some(Gote)))
    }
    "try and check" in {
      result(kif("トライ勝ち")) must_== ((Status.TryRule, Some(Gote)))
      kif("トライ負け").status must_== Status.TryRule
      result(kif("王手勝ち")) must_== ((Status.Check, Some(Gote)))
    }
    "max moves is a draw" in {
      val g = csa("MAX_MOVES")
      result(g) must_== ((Status.Draw, None))
      lila.game.StatusText(g.status, g.winnerColor) must_== "The game is a draw."
    }
    "unknown finish without winner exports no empty winner" in {
      lila.game.StatusText(Status.UnknownFinish, None) must not contain " wins."
    }
  }

  "player names" should {
    "be bounded" in {
      val g = kif("投了", s"先手：${"a" * 5000}\n後手：bob\n")
      g.sentePlayer.name.map(_.length) must beSome(ImportData.maxNameLength)
      g.gotePlayer.name must beSome("bob")
    }
  }
}
