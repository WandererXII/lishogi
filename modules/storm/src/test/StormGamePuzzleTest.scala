package lila.storm

import org.specs2.mutable.Specification
import reactivemongo.api.bson._

class StormGamePuzzleTest extends Specification {

  import StormBsonHandlers._

  private val initial = "lnsgkgsnl/1r5b1/ppppppppp/9/9/9/PPPPPPPPP/1B5R1/LNSGKGSNL b - 1"

  private def doc(line: String, gameId: Option[String]) =
    BSONDocument(
      "_id"    -> "abcde",
      "sfen"   -> initial,
      "line"   -> line,
      "rating" -> 1500,
    ) ++ gameId.fold(BSONDocument())(g => BSONDocument("gameId" -> g))

  "storm puzzle reader" should {
    "keep tsume puzzles as they are" in {
      val p = StormPuzzleBSONReader.readOpt(doc("7g7f 3c3d 2g2f", None)).get
      p.sfen.value must_== initial
      p.line.toList.map(_.usi) must_== List("7g7f", "3c3d", "2g2f")
      p.sfen.color must beSome(shogi.Sente: shogi.Color)
      p.lastUsi must beNone
      (StormJson.puzzleWrites.writes(p) \ "lastUsi").toOption must beNone
    }
    "play the initial move of game puzzles" in {
      val p = StormPuzzleBSONReader.readOpt(doc("7g7f 3c3d 2g2f 8c8d", Some("gameid12"))).get
      p.sfen.color must beSome(shogi.Gote: shogi.Color)
      p.sfen.value must startWith("lnsgkgsnl/1r5b1/ppppppppp/9/9/2P6/PP1PPPPPP/1B5R1/LNSGKGSNL w -")
      p.line.toList.map(_.usi) must_== List("3c3d", "2g2f", "8c8d")
      p.lastUsi.map(_.usi) must beSome("7g7f")
      (StormJson.puzzleWrites.writes(p) \ "lastUsi").asOpt[String] must beSome("7g7f")
    }
    "drop game puzzles without a solution or with an illegal initial move" in {
      StormPuzzleBSONReader.readOpt(doc("7g7f", Some("gameid12"))) must beNone
      StormPuzzleBSONReader.readOpt(doc("7g7e 3c3d", Some("gameid12"))) must beNone
    }
  }
}
