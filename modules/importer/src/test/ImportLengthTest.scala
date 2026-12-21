package lila.importer

import org.specs2.mutable.Specification

class ImportLengthTest extends Specification {

  private val moves = "手合割：平手\n手数----指手---------消費時間--\n1 ７六歩(77)\n2 ３四歩(33)\n3 投了\n"
  private def longKif(len: Int) = {
    val pad = ("*" + "あ" * 99 + "\n") * (len / 101 + 1)
    (moves + pad) take len
  }
  private val form = new ImporterForm

  "notation length" should {
    "store and hash the whole notation between 32K and 64K" in {
      val kif = longKif(50000)
      kif.length must_== 50000
      val ni = ImportData(kif, None).preprocess(None).toOption.get.game.sloppy.notationImport.get
      ni.notation must_== kif
      ni.h.map(_.value.toList) must_== Some(lila.game.NotationImport.hash(kif).value.toList)
    }
    "accept up to the limit and refuse longer notations in the form" in {
      form.importForm.bind(Map("notation" -> longKif(ImportData.maxLength))).errors must beEmpty
      form.importForm
        .bind(Map("notation" -> longKif(ImportData.maxLength + 1)))
        .errors
        .map(_.message) must contain("error.maxLength")
    }
    "not render a maxlength attribute constraint" in {
      form.importForm("notation").constraints.map(_._1) must not(contain("constraint.maxLength"))
    }
  }
}
