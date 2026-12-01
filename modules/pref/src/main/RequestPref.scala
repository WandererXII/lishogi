package lila.pref

import play.api.mvc.RequestHeader

object RequestPref {

  import Pref.default

  def queryParamOverride(req: RequestHeader)(pref: Pref): Pref =
    queryParam(req, "bg").fold(pref) { bg =>
      if (bg == Background.dark.key || bg == Background.light.key)
        pref.copy(
          background = bg,
        )
      else pref
    }

  def fromRequest(req: RequestHeader, languageNotation: Boolean = true): Pref = {

    def paramOrSession(name: String, valid: String => Boolean): Option[String] =
      queryParam(req, name).filter(valid) orElse req.session.get(name).filter(valid)

    val bitValues = Set("0", "1")

    default.copy(
      background = paramOrSession("bg", Background.contains) | default.background,
      theme = paramOrSession("theme", Theme.contains) | default.theme,
      pieceSet =
        paramOrSession("pieceSet", PieceSet.contains).map(PieceSet(_).key) | default.pieceSet,
      chuPieceSet = paramOrSession("chuPieceSet", ChuPieceSet.contains)
        .map(ChuPieceSet(_).key) | default.chuPieceSet,
      kyoPieceSet = paramOrSession("kyoPieceSet", KyoPieceSet.contains)
        .map(KyoPieceSet(_).key) | default.kyoPieceSet,
      dobutsuPieceSet = paramOrSession("dobutsuPieceSet", DobutsuPieceSet.contains)
        .map(DobutsuPieceSet(_).key) | default.dobutsuPieceSet,
      soundSet =
        paramOrSession("soundSet", SoundSet.contains).map(SoundSet(_).key) | default.soundSet,
      clockSoundSet = paramOrSession("clockSoundSet", ClockSoundSet.contains).map(
        ClockSoundSet(_).key,
      ) | default.clockSoundSet,
      bgImg = req.session.get("bgImg").filter(lila.common.Form.isValidUrl),
      notation = paramOrSession("notation", Notations.allToString.contains)
        .flatMap(_.toIntOption) | defaultNotation(req, languageNotation),
      thickGrid = paramOrSession("thickGrid", bitValues).flatMap(_.toIntOption) | default.thickGrid,
    )
  }

  private def queryParam(req: RequestHeader, name: String): Option[String] =
    req.queryString.get(name).flatMap(_.headOption).filter { v =>
      v.nonEmpty && v != "auto"
    }

  private def defaultNotation(req: RequestHeader, languageNotation: Boolean): Int =
    if (languageNotation && req.acceptLanguages.headOption.exists(_.language == "ja"))
      Notations.japanese.index
    else default.notation

}
