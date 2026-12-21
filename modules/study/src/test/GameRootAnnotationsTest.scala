package lila.study

import org.specs2.mutable.Specification

import shogi.format.Glyph
import shogi.format.Glyphs
import shogi.format.forsyth.Sfen
import shogi.format.usi.Usi
import shogi.variant.Standard

import lila.db.dsl._
import lila.tree.Eval.Score
import lila.tree.Node.Comment
import lila.tree.Node.Shape
import lila.tree.Node.Shapes

class GameRootAnnotationsTest extends Specification {

  import BSONHandlers._

  private def root(usis: List[String], sfen: Option[Sfen] = None) = GameToRoot(
    Node.GameMainline("abcdefgh", 0, Standard, usis.map(Usi(_).get).toVector, sfen, None),
  )

  private val rootComment =
    Comment(Comment.Id("aaaa"), Comment.Text("start"), Comment.Author.User("bob", "bob"))
  private val shapes =
    Shapes(List(Shape.Circle("green", Left(shogi.Square.fromKey("5e").get), None)))

  private def annotate(r: Node.Root) = (for {
    a <- r.setCommentAt(rootComment, Path.root)
    b <- a.setShapesAt(shapes, Path.root)
    c <- b.toggleGlyphAt(Glyph.MoveOrDropAssessment.good, Path.root)
  } yield c.copy(score = Some(Score.cp(lila.tree.Eval.Cp(42))))).get

  private def write(r: Node.Root): Bdoc = NodeRootBSONHandler.writeTry(r).get
  private def rewrite(r: Node.Root)     = NodeRootBSONHandler.readTry(write(r)).get

  private def intact(r: Node.Root) = {
    r.comments.value.map(_.text.value) must_== List("start")
    r.shapes must_== shapes
    r.glyphs must_== Glyphs.fromList(List(Glyph.MoveOrDropAssessment.good))
    r.score.map(_.value) must_== Some(Left(lila.tree.Eval.Cp(42)))
  }

  private val game = List("7g7f", "3c3d", "2g2f")

  // a variation on the first move and one on the second
  private val withVariations = {
    val g                  = annotate(root(game))
    def nodeOf(u: String*) = { val r = root(u.toList); r.children.nodeAt(r.mainlinePath).get }
    val v1                 = nodeOf("2g2f")
    val v2                 = nodeOf("7g7f", "8c8d")
    val withV1             = g.addChild(v1)
    (withV1.withChildren(_.addNodeAt(v2, g.mainlinePath.take(1))).get, v1, v2)
  }

  "annotations on the initial position of a game chapter" should {
    "survive repeated rewrites, without multiplying" in {
      intact((1 to 4).foldLeft(annotate(root(game)))((r, _) => rewrite(r)))
    }
    "survive deleting a variation" in {
      val (r, v1, _) = withVariations
      val deleted    = rewrite(rewrite(r).withChildren(_.deleteNodeAt(Path.root + v1)).get)
      deleted.children.nodes must haveSize(1)
      intact(deleted)
    }
    "survive promoting a variation" in {
      val (r, v1, v2) = withVariations
      val path        = r.mainlinePath.take(1) + v2
      intact(rewrite(rewrite(r).withChildren(_.promoteToMainlineAt(path)).get))
      intact(rewrite(rewrite(r).withChildren(_.promoteToMainlineAt(Path.root + v1)).get))
    }
    "use the same key as single field writes" in {
      Path.root.toDbField(root(game)) must_== s"root.${Path.gameMainlineExtensionDbKey}.0"
      val late = annotate(
        root(
          List("3c3d"),
          Sfen("lnsgkgsnl/1r5b1/ppppppppp/9/9/2P6/PP1PPPPPP/1B5R1/LNSGKGSNL w - 2").some,
        ),
      )
      late.ply must_== 1
      write(late)
        .getAsOpt[Bdoc](Path.gameMainlineExtensionDbKey)
        .get
        .elements
        .map(_.name)
        .toList must_== List("1")
      intact(rewrite(late))
    }
    "be removable" in {
      val r       = rewrite(annotate(root(game)))
      val cleared = r.deleteCommentAt(rootComment.id, Path.root).get
      rewrite(cleared).comments.value must beEmpty
    }
    "survive in a game without moves" in {
      intact(rewrite(annotate(root(Nil))))
    }
    "not touch unannotated roots" in {
      val r = rewrite(root(game))
      r.comments.value must beEmpty
      write(r).getAsOpt[Bdoc](Path.gameMainlineExtensionDbKey).get.isEmpty must beTrue
    }
  }
}
