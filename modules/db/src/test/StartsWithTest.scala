package lila.db

import org.specs2.mutable.Specification
import reactivemongo.api.bson._

import lila.db.dsl._

class StartsWithTest extends Specification {

  "escapeRegex" should {
    "escape every metacharacter" in {
      escapeRegex("""a\^$.|?*+()[]{}b""") must_== """a\\\^\$\.\|\?\*\+\(\)\[\]\{\}b"""
    }
    "leave plain text alone" in {
      escapeRegex("lishogi-") must_== "lishogi-"
      escapeRegex("ab cd:") must_== "ab cd:"
    }
    "build a literal prefix pattern" in {
      $doc("f" $startsWith "((") must_== $doc("f" -> BSONRegex("""^\(\(""", ""))
    }
  }
}
