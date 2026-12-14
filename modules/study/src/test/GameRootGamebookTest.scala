package lila.study

import org.specs2.mutable.Specification

import shogi.format.Tag
import shogi.format.Tags
import shogi.format.usi.Usi
import shogi.variant.Standard

import lila.common.Centis
import lila.db.dsl._
import lila.tree.Node.Comment
import lila.tree.Node.Gamebook

class GameRootGamebookTest extends Specification {

  import BSONHandlers._

  private val usis   = Vector("7g7f", "3c3d", "2g2f", "8c8d").map(Usi(_).get)
  private val clocks = Vector(60000, 59000, 58000, 57000, 56000).map(Centis(_))
  private def gm(nb: Int) =
    Node.GameMainline("gbooktst", 0, Standard, usis.take(nb), None, clocks.some)

  // a 3 moves game followed by a move added by the user
  private val full = GameToRoot(gm(4)).copy(gameMainline = Some(gm(3)))
  private val path = full.mainlinePath

  private def gb(s: String) = Gamebook(deviation = s"$s deviation".some, hint = s"$s hint".some)

  private val withGamebook = (0 to 4).foldLeft(full) { (r, i) =>
    r.setGamebookAt(gb(i.toString), path.take(i)).get
  }

  private def write(r: Node.Root): Bdoc = NodeRootBSONHandler.writeTry(r).get
  private def read(d: Bdoc): Node.Root  = NodeRootBSONHandler.readTry(d).get
  private def rewrite(r: Node.Root)     = read(write(r))
  private def gamebooks(r: Node.Root)   = (0 to 4).map(i => r.nodeAt(path.take(i)).get.gamebook)

  private val expected = (0 to 4).map(i => gb(i.toString).some)

  private def chapter(root: Node.Root, tags: Tags) = Chapter.make(
    studyId = Study.Id("study123"),
    name = Chapter.Name("test"),
    setup = Chapter.Setup(None, Standard, shogi.Sente),
    root = root,
    tags = tags,
    order = 1,
    ownerId = "bob",
    practice = false,
    gamebook = true,
    conceal = None,
  )

  "gamebook on a game chapter" should {
    "survive rewrites on every node" in {
      gamebooks((1 to 3).foldLeft(withGamebook)((r, _) => rewrite(r))) must_== expected
    }
    "be read from single field writes" in {
      val doc = write(full)
      val ext = Path.gameMainlineExtensionDbKey
      path.take(2).toDbField(full) must_== s"root.$ext.2"
      val r = read((doc -- ext) ++ $doc(ext -> $doc("2" -> $doc("ga" -> gb("2")))))
      gamebooks(r) must_== Vector(None, None, gb("2").some, None, None)
      gamebooks(rewrite(r)) must_== gamebooks(r)
    }
    "stay with other annotations" in {
      val comment =
        Comment(Comment.Id("aaaa"), Comment.Text("hi"), Comment.Author.User("bob", "bob"))
      val r = rewrite(withGamebook.setCommentAt(comment, path.take(2)).get)
      gamebooks(r) must_== expected
      r.nodeAt(path.take(2)).get.comments.value must haveSize(1)
    }
    "be removable, without leaving an entry" in {
      val r = rewrite(rewrite(withGamebook).setGamebookAt(Gamebook(None, None), path.take(2)).get)
      gamebooks(r) must_== expected.updated(2, None)
      write(r)
        .getAsOpt[Bdoc](Path.gameMainlineExtensionDbKey)
        .get
        .elements
        .map(_.name)
        .toSet must_==
        Set("0", "1", "3")
    }
    "not leak into the cached game" in {
      rewrite(withGamebook)
      gamebooks(rewrite(full)) must_== Vector.fill(5)(None)
    }
  }

  "time control tags" should {
    val tags = Tags(List(Tag(_.TimeControl, "5分+30秒")))
    "not change the root clock of a game chapter" in {
      StudyTags.setRootClockFromTags(chapter(full, tags)) must beNone
      StudyTags.setRootClockFromTags(chapter(full, Tags.empty)) must beNone
      rewrite(full).clock must_== Some(Centis(60000))
    }
    "change it on a normal chapter" in {
      val normal = full.copy(gameMainline = None)
      StudyTags.setRootClockFromTags(chapter(normal, tags)).flatMap(_.root.clock) must_==
        Some(Centis(30000))
    }
  }
}
