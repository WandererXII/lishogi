package lila.timeline

import play.api.libs.json._

import org.specs2.mutable.Specification

import lila.hub.actorApi.timeline._

class ArticlePublishedDecodeTest extends Specification {

  "article-published entry" should {
    val atom  = ArticlePublished("someauthor", "abcd1234")
    val entry = Entry.make(atom)

    "be stored with the persisted type and data" in {
      entry.typ must_== "article-published"
      entry.data.getAsOpt[String]("author") must beSome("someauthor")
      entry.data.getAsOpt[String]("id") must beSome("abcd1234")
    }

    "decode back to the atom" in {
      val read = Entry.EntryBSONHandler.readTry(Entry.EntryBSONHandler.writeTry(entry).get).get
      read.decode must beSome(atom: Atom)
      read.userIds must_== List("someauthor")
      read.okForKid must beTrue
    }

    "write JSON data" in {
      val js = Json.toJson(entry)(Entry.entryWrites)
      (js \ "type").as[String] must_== "article-published"
      (js \ "data" \ "author").as[String] must_== "someauthor"
      (js \ "data" \ "id").as[String] must_== "abcd1234"
    }
  }
}
