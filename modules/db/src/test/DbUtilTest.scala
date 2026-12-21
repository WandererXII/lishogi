// RM's WriteError / DefaultWriteResult are package-private, hence this package
package reactivemongo.api.commands

import org.specs2.mutable.Specification

import lila.db.ByteArray
import lila.db.isDuplicateKey

class DbUtilTest extends Specification {

  private def result(c: Option[Int], errors: Seq[WriteError]): WriteResult =
    DefaultWriteResult(
      ok = false,
      n = 0,
      writeErrors = errors,
      writeConcernError = None,
      code = c,
      errmsg = None,
    )

  "ByteArray" should {
    "compare by content" in {
      ByteArray(Array[Byte](1, 2)) must_== ByteArray(Array[Byte](1, 2))
      ByteArray(Array[Byte](1, 2)).hashCode must_== ByteArray(Array[Byte](1, 2)).hashCode
      ByteArray(Array[Byte](1, 2)) must_!= ByteArray(Array[Byte](1, 3))
    }
  }

  "isDuplicateKey" should {
    "detect code" in {
      isDuplicateKey(result(Some(11000), Nil)) must beTrue
    }
    "detect write errors only" in {
      isDuplicateKey(result(None, Seq(WriteError(0, 11000, "dup")))) must beTrue
    }
    "ignore other errors" in {
      isDuplicateKey(result(Some(121), Seq(WriteError(0, 121, "x")))) must beFalse
      isDuplicateKey(result(None, Nil)) must beFalse
    }
  }
}
