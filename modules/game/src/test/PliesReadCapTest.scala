package lila.game

import shogi.format.usi.Usi
import shogi.variant.Standard

import lila.db.ByteArray

class PliesReadCapTest extends org.specs2.mutable.Specification {

  private val max = Game.maxPlies(Standard)
  private val usis = Vector.tabulate(max + 1) { i =>
    Usi(if (i % 2 == 0) "5g5f" else "5c5d").get
  }

  "usi read" should {
    "cap at maxPlies" in {
      val bytes = ByteArray(shogi.format.usi.Binary.encode(usis, Standard))
      BinaryFormat.usi.read(bytes, Standard).size must_== max
    }
    "keep exactly maxPlies" in {
      val bytes = ByteArray(shogi.format.usi.Binary.encode(usis take max, Standard))
      BinaryFormat.usi.read(bytes, Standard).size must_== max
    }
  }
}
