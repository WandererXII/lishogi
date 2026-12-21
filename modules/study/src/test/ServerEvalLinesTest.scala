package lila.study

import org.specs2.mutable.Specification

import shogi.format.Glyph
import shogi.format.Glyphs
import shogi.format.usi.Usi
import shogi.variant.Minishogi
import shogi.variant.Standard

import lila.tree.Eval
import lila.tree.Node.Comment
import lila.tree.Node.Comments
import lila.tree.Node.Shape
import lila.tree.Node.Shapes

class ServerEvalLinesTest extends Specification {

  private def u(s: String) = Usi(s).get
  private def play(parent: RootOrNode, usis: List[String]): Node = {
    val n = AnaUsi.node(parent, u(usis.head), Standard).toOption.get
    if (usis.tail.isEmpty) n else n.copy(children = Node.Children(Vector(play(n, usis.tail))))
  }
  private val start                = Node.Root.default(Standard)
  private def rootOf(nodes: Node*) = start.copy(children = Node.Children(nodes.toVector))

  "new moves" should {
    "be played on the parent" in {
      val n = AnaUsi.node(start, u("7g7f"), Standard).toOption.get
      n.ply must_== 1
      AnaUsi.node(n, u("2g2f"), Standard).toOption must beNone
      AnaUsi.node(start, u("7g7f"), Minishogi).toOption must beNone
    }
  }

  "clearAnnotations" should {
    "clear the root" in {
      val n  = play(start, List("7g7f", "3c3d"))
      val co = Comments(List(Comment(Comment.Id.make, Comment.Text("t"), Comment.Author.Lishogi)))
      val sh = Shapes(List(Shape.Circle("g", Left(shogi.Square.SQ5E), None)))
      val gl = Glyphs.fromList(List(Glyph.MoveOrDropAssessment.good))
      val sc = Eval.Score.cp(Eval.Cp(3)).some
      rootOf(n.copy(comments = co, score = sc))
        .copy(comments = co, shapes = sh, glyphs = gl, score = sc)
        .clearAnnotations must_== rootOf(n)
    }
  }

  "limitLines" should {
    "keep room for moves" in {
      val line = play(start, List("7g7f", "3c3d", "2g2f"))
      val many = Vector.fill(Chapter.maxNodesWithEngineLines - 4)(play(start, List("9g9f")))
      val root = start.copy(children = Node.Children(many))
      ServerEval.limitLines(root, List(root -> line.some, root -> line.some, root -> None)) must_==
        List(line.some, None, None)
      // existing nodes don't count
      val full = start.copy(children = Node.Children(many :+ line))
      ServerEval.limitLines(full, List(full -> line.some, full -> line.some)) must_==
        List(line.some, line.some)
    }
    "keep existing lines above the limit" in {
      val line = play(start, List("7g7f", "3c3d", "2g2f"))
      val many = Vector.fill(Chapter.maxNodesWithEngineLines + 10)(play(start, List("9g9f")))
      val root = start.copy(children = Node.Children(many :+ line))
      val more = play(start, List("7g7f", "3c3d", "2g2f", "8c8d"))
      ServerEval.limitLines(
        root,
        List(root -> line.some, root -> more.some, root -> line.some),
      ) must_== List(line.some, None, line.some)
    }
  }
}
