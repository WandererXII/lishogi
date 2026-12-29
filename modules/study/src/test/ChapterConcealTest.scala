package lila.study

import org.specs2.mutable.Specification

import shogi.format.Tags

class ChapterConcealTest extends Specification {

  private val withMoves = NotationImport("PI\n+\n+7776FU\n-3334FU", Nil).toOption.get
  private val noMoves   = NotationImport("PI\n+", Nil).toOption.get

  private val data = ChapterMaker.Data(Chapter.Name("test"), mode = ChapterMaker.Mode.Conceal.key)

  private def chapter(
      imported: NotationImport.Result,
      gameId: Option[String] = None,
      fromNotation: Boolean = false,
  ) =
    Chapter.make(
      studyId = Study.Id("study"),
      name = Chapter.Name("test"),
      setup = Chapter
        .Setup(gameId, imported.variant, shogi.Sente, fromNotation = fromNotation),
      root = imported.root,
      tags = Tags.empty,
      order = 1,
      ownerId = "owner",
      practice = false,
      gamebook = false,
      conceal = None,
    )

  "a new chapter" should {
    "hide its moves from the start" in {
      data.concealFrom(withMoves.root) must beSome(Chapter.Ply(withMoves.root.ply))
    }
    "not hide anything without moves" in {
      data.concealFrom(noMoves.root) must beNone
    }
    "not hide anything in another mode" in {
      data.copy(mode = ChapterMaker.Mode.Normal.key).concealFrom(withMoves.root) must beNone
    }
  }

  "an existing chapter" should {
    "hide the moves of an imported notation or game" in {
      chapter(withMoves, fromNotation = true).canConceal must beTrue
      chapter(withMoves, gameId = Some("abcdefgh")).canConceal must beTrue
    }
    "not hide moves made in the study, or no moves" in {
      chapter(withMoves).canConceal must beFalse
      chapter(noMoves, fromNotation = true).canConceal must beFalse
    }
  }
}
