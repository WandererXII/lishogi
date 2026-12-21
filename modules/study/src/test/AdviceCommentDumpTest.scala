package lila.study

import org.specs2.mutable._

import shogi.format.usi.Usi
import shogi.format.usi.UsiCharPair
import shogi.variant

import lila.tree.Node.Comment
import lila.tree.Node.Comments

final class AdviceCommentDumpTest extends Specification {

  implicit private val flags: NotationDump.WithFlags = NotationDump.WithFlags(
    csa = false,
    comments = true,
    variations = true,
    shiftJis = false,
    clocks = false,
  )

  private val root = Node.Root.default(variant.Standard)

  private def node(usi: String, comments: Comments) = {
    val u = Usi(usi).get
    Node(
      id = UsiCharPair(u, variant.Standard),
      ply = 1,
      usi = u,
      sfen = shogi.Position(root.sfen.some, variant.Standard)(u).toOption.get.toSfen,
      check = false,
      clock = None,
      comments = comments,
      children = Node.emptyChildren,
      forceVariation = false,
    )
  }

  private def comment(text: String, by: Comment.Author) =
    Comment(Comment.Id.make, Comment.Text(text), by)

  "study export" should {
    "render lishogi advice comments, keep user comments as is" in {
      val template = "i18n{mistake;}i18n{dotSymbol;} i18n{bestMoveWasX;[usi:1.2b3c+]}"
      val n = node(
        "5g5f",
        Comments(
          List(
            comment(template, Comment.Author.Lishogi),
            comment(template, Comment.Author.External("me")),
          ),
        ),
      )
      val tree = root.copy(children = Node.Children(Vector(n)))
      NotationDump.toMoves(tree, variant.Standard) must beLike { case Vector(move) =>
        move.comments must_== List(
          "Mistake. Best move was 2b3c+",
          template,
        )
      }
    }
  }
}
