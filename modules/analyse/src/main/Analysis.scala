package lila.analyse

import org.joda.time.DateTime

import shogi.Color
import shogi.format.forsyth.Sfen
import shogi.variant.Variant

import lila.tree.Eval

case class Analysis(
    id: String, // game ID, or chapter ID if studyId is set
    studyId: Option[String],
    postGameStudies: Set[Analysis.PostGameStudy],
    infos: List[Info],
    startPly: Int,
    uid: Option[String], // requester lishogi ID
    by: Option[String],  // analyser lishogi ID
    date: DateTime,
    startEval: Option[Eval] = None,
) {

  // eval before the first move, none if unknown
  lazy val startInfo: Option[Info] = startEval.map(Info(startPly, _))

  def withDefaultStartEval(variant: Variant, initialSfen: Option[Sfen]): Analysis =
    if (
      startEval.isEmpty && startPly == 0 && variant.standard &&
      initialSfen.forall(_.initialOf(variant))
    ) copy(startEval = Info.start(startPly).eval.some)
    else this

  def withDefaultStartEval(game: lila.game.Game): Analysis =
    withDefaultStartEval(game.variant, game.initialSfen)

  lazy val infoAdvices: InfoAdvices = {
    (startInfo :: infos.map(some)) sliding 2 collect { case List(prev, Some(info)) =>
      info -> {
        info.hasVariation ?? prev.flatMap(Advice(_, info))
      }
    }
  }.toList

  lazy val advices: List[Advice] = infoAdvices.flatMap(_._2)

  def summary: List[(Color, List[(Advice.Judgement, Int)])] =
    Color.all map { color =>
      color -> (Advice.Judgement.all map { judgment =>
        judgment -> (advices count { adv =>
          adv.color == color && adv.judgment == judgment
        })
      })
    }

  def valid = infos.nonEmpty

  def nbEmptyInfos       = infos.count(_.isEmpty)
  def emptyRatio: Double = nbEmptyInfos.toDouble / infos.size.atLeast(1)
}

object Analysis {

  import reactivemongo.api.bson._

  import lila.db.BSON

  case class PostGameStudy(studyId: String, chapterId: String)

  type ID = String

  implicit private[analyse] val postGameStudyBSONHandler: BSONDocumentHandler[PostGameStudy] =
    Macros.handler[PostGameStudy]

  implicit private[analyse] val analysisBSONHandler: BSON[Analysis] = new BSON[Analysis] {
    def reads(r: BSON.Reader) = {
      val startPly = r intD "ply"
      val raw      = r str "data"
      Analysis(
        id = r str "_id",
        studyId = r strO "studyId",
        postGameStudies = r.getD[Set[PostGameStudy]]("pgs", Set.empty[PostGameStudy]),
        infos = Info.decodeList(raw, startPly),
        startPly = startPly,
        uid = r strO "uid",
        by = r strO "by",
        date = r date "date",
        startEval = r strO "se" map (Info.decodeEval(startPly, _)),
      )
    }
    def writes(w: BSON.Writer, o: Analysis) =
      BSONDocument(
        "_id"     -> o.id,
        "studyId" -> o.studyId,
        "pgs"     -> (o.postGameStudies.nonEmpty).option(o.postGameStudies),
        "data"    -> Info.encodeList(o.infos),
        "ply"     -> w.intO(o.startPly),
        "uid"     -> o.uid,
        "by"      -> o.by,
        "date"    -> w.date(o.date),
        "se"      -> o.startEval.map(e => Info(o.startPly, e.dropBest).encode),
      )
  }
}
