package lila.study

import org.specs2.mutable.Specification

import shogi.format.Glyph
import shogi.format.Glyphs
import shogi.format.usi.Usi
import shogi.variant.Standard

import lila.db.dsl._
import lila.tree.Node.Comment

class GameRootRewriteTest extends Specification {

  import BSONHandlers._

  private val usis = List("7g7f", "3c3d", "2g2f", "8c8d", "2f2e").map(Usi(_).get)

  private def gameMainline(nb: Int) = Node.GameMainline(
    id = "abcdefgh",
    part = 0,
    variant = Standard,
    usis = usis.take(nb).toVector,
    initialSfen = None,
    clocks = None,
  )

  // a 3 moves game followed by 2 moves added by the user
  private val full = GameToRoot(gameMainline(5)).copy(gameMainline = Some(gameMainline(3)))
  private val path = full.mainlinePath

  private def comment(id: String, text: String) =
    Comment(Comment.Id(id), Comment.Text(text), Comment.Author.User("bob", "bob"))

  private val good = Glyphs.fromList(List(Glyph.MoveOrDropAssessment.good))

  private val commented = (for {
    a <- full.setCommentAt(comment("aaaa", "game move"), path.take(2))
    b <- a.setCommentAt(comment("cccc", "last game move"), path.take(3))
    c <- b.setCommentAt(comment("bbbb", "first after"), path.take(4))
    d <- c.setCommentAt(comment("dddd", "second after"), path.take(5))
    e <- d.toggleGlyphAt(Glyph.MoveOrDropAssessment.good, path.take(4))
  } yield e).get

  private def write(r: Node.Root): Bdoc = NodeRootBSONHandler.writeTry(r).get
  private def read(d: Bdoc): Node.Root  = NodeRootBSONHandler.readTry(d).get
  private def rewrite(r: Node.Root)     = read(write(r))
  private def texts(r: Node.Root)       = r.mainline.map(_.comments.value.map(_.text.value))
  private def extensionKeys(r: Node.Root) =
    write(r).getAsOpt[Bdoc](Path.gameMainlineExtensionDbKey).get.elements.map(_.name).toSet

  private val expected =
    Vector(
      Nil,
      List("game move"),
      List("last game move"),
      List("first after"),
      List("second after"),
    )

  "game root rewrites" should {
    "keep every comment exactly once" in {
      val r = (1 to 4).foldLeft(commented)((r, _) => rewrite(r))
      texts(r) must_== expected
      r.mainline.lift(3).map(_.glyphs) must_== Some(good)
    }
    "store only game moves as extensions" in {
      extensionKeys(commented) must_== Set("2", "3")
    }
    "not bring back the old text of an edited comment" in {
      val r      = rewrite(rewrite(commented))
      val edited = r.setCommentAt(comment("bbbb", "edited"), path.take(4)).get
      // same field as ChapterRepo.setComments, the rest of the document stays
      val key    = path.take(4).toDbField(r).stripPrefix("root.")
      val node   = edited.children.nodeAt(path.take(4)).get
      val doc    = write(r) -- key
      val stored = doc ++ $doc(key -> writeNode(node))
      texts(read(stored)) must_== expected.updated(3, List("edited"))
      texts(rewrite(read(stored))) must_== expected.updated(3, List("edited"))
    }
    "keep variations, also after a deletion" in {
      val other = GameToRoot(gameMainline(0).copy(usis = Vector("7g7f", "8c8d").map(Usi(_).get)))
      val node = other.children
        .nodeAt(other.mainlinePath)
        .get
        .copy(comments = lila.tree.Node.Comments(List(comment("eeee", "variation"))))
      val r = rewrite(rewrite(commented.withChildren(_.addNodeAt(node, path.take(1))).get))
      texts(r) must_== expected
      r.children.nodeAt(path.take(1) + node).map(_.comments.value.map(_.text.value)) must_==
        Some(List("variation"))
      val deleted = rewrite(rewrite(r.withChildren(_.deleteNodeAt(path.take(5))).get))
      texts(deleted) must_== expected.take(4)
    }
    "handle a game without moves" in {
      val r = rewrite(rewrite(commented.copy(gameMainline = Some(gameMainline(0)))))
      texts(r) must_== expected
    }
  }
}
