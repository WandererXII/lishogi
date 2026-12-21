package lila.article

import org.specs2.mutable.Specification

class ArticleFormTest extends Specification {

  private def bindLang(code: String) =
    ArticleForm.contentSetup.bind(
      Map(
        "langCode" -> code,
        "title"    -> "Some title",
        "intro"    -> "An intro long enough",
        "body"     -> ("body " * 20),
      ),
    )

  private def content(translator: Option[String]) =
    Article.Content(
      title = "Title",
      slug = "title",
      image = "",
      intro = "intro text here",
      body = "b" * 60,
      translator = translator,
    )

  "langCode" should {
    "accept every offered language, Chinese included" in {
      lila.i18n.LangList.allByLangCodesSorted
        .map(_._1)
        .filter(c => bindLang(c).hasErrors) must beEmpty
      bindLang("zh-Hans").hasErrors must beFalse
      bindLang("zh-Hant").hasErrors must beFalse
      bindLang("en").value.map(_.langCode) must beSome("en")
    }
    "reject codes not in the list" in {
      List("xx", "abc", "a.b", "$ab", "", "zh").filter(c => !bindLang(c).hasErrors) must beEmpty
      bindLang("a.b").errors.map(_.key) must contain("langCode")
    }
  }

  "edit form" should {
    "carry the stored translator, so the rendered input posts it back" in {
      val f = ArticleForm.edit("ja", content(Some("Taro")))
      f("translator").value must beSome("Taro")
      ArticleForm.contentSetup.bind(f.data).value.flatMap(_.translator) must beSome("Taro")
    }
    "have no translator value when none is stored" in {
      ArticleForm.edit("ja", content(None))("translator").value.exists(_.nonEmpty) must beFalse
      ArticleForm.edit("ja", content(Some("")))("translator").value.exists(_.nonEmpty) must beFalse
    }
  }

  "state form" should {
    "bind boost from the body" in {
      ArticleForm.state.bind(Map("state" -> "published", "boost" -> "7")).value must beSome(
        ("published", Some(7)),
      )
      ArticleForm.state.bind(Map("state" -> "published")).value must beSome(("published", None))
      ArticleForm.state.bind(Map("state" -> "published", "boost" -> "-1")).hasErrors must beTrue
    }
  }
}
