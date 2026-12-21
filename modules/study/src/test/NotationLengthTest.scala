package lila.study

import org.specs2.mutable.Specification

import lila.importer.ImportData

class NotationLengthTest extends Specification {

  private val moves = "手合割：平手\n手数----指手---------消費時間--\n1 ７六歩(77)\n2 ３四歩(33)\n3 投了\n"
  private def longKif(len: Int) = {
    val pad = ("*" + "あ" * 99 + "\n") * (len / 101 + 1)
    (moves + pad) take len
  }
  private val atLimit = longKif(ImportData.maxLength)
  private val tooLong = longKif(ImportData.maxLength + 1)

  "notation length limit" should {
    "accept up to the limit" in {
      NotationImport.userAnalysis(atLimit).isValid must beTrue
      NotationImport(atLimit, Nil).isValid must beTrue
    }
    "refuse longer notations" in {
      NotationImport.userAnalysis(tooLong).toEither must beLeft(
        s"Maximum length is ${ImportData.maxLength}",
      )
      NotationImport(tooLong, Nil).toEither must beLeft(
        s"Maximum length is ${ImportData.maxLength}",
      )
    }
    "refuse longer notations in the analysis board form" in {
      val form = StudyForm.importFree.form
      form.bind(Map("notation" -> atLimit)).errors must beEmpty
      form.bind(Map("notation" -> tooLong)).errors.map(_.message) must contain("error.maxLength")
    }
  }
}
