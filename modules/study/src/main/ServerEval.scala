package lila.study

import scala.concurrent.Promise
import scala.concurrent.duration._

import play.api.libs.json._

import shogi.format.Glyphs
import shogi.format.usi.UciToUsi
import shogi.format.usi.Usi
import shogi.format.usi.UsiCharPair

import lila.analyse.Analysis
import lila.analyse.Info
import lila.hub.actorApi.shoginet.PostGameStudyRequest
import lila.hub.actorApi.shoginet.StudyChapterRequest
import lila.tree.Node.Comment
import lila.tree.Node.Comments
import lila.user.User

object ServerEval {

  final class Requester(
      shoginet: lila.hub.actors.Shoginet,
      chapterRepo: ChapterRepo,
  )(implicit ec: scala.concurrent.ExecutionContext) {

    private val onceEvery = lila.memo.OnceEvery(5 minutes)

    // onDeclined is called when shoginet refuses the request (e.g. daily limit)
    // or fails to handle it, so the pending eval doesn't stay stuck
    def apply(study: Study, chapter: Chapter, userId: User.ID)(onDeclined: => Unit): Funit =
      chapter.serverEval.fold(true) { eval =>
        !eval.done && onceEvery(chapter.id.value)
      } ?? {
        chapterRepo.startServerEval(chapter) >>- {
          val accepted = Promise[Boolean]()
          accepted.future onComplete { res =>
            res.failed foreach { e =>
              logger.warn(s"Server eval request failed for ${study.id}/${chapter.id}", e)
            }
            if (!res.getOrElse(false))
              (chapterRepo.clearPendingServerEval(chapter) >>- onDeclined).unit
          }
          chapter.setup.gameId
            .ifTrue(chapter.isFirstGameRootChapter)
            .fold {
              shoginet ! StudyChapterRequest(
                studyId = study.id.value,
                chapterId = chapter.id.value,
                initialSfen = chapter.root.sfen.some,
                variant = chapter.setup.variant,
                moves = chapter.root.mainline.map(_.usi).toList,
                userId = userId,
                accepted = accepted,
              )
            } { gameId =>
              shoginet ! PostGameStudyRequest(
                userId = userId,
                gameId = gameId,
                studyId = study.id.value,
                chapterId = chapter.id.value,
                accepted = accepted,
              )
            }
        }
      }
  }

  final class Merger(
      sequencer: StudySequencer,
      socket: StudySocket,
      chapterRepo: ChapterRepo,
  )(implicit ec: scala.concurrent.ExecutionContext) {

    def apply(analysis: Analysis, complete: Boolean): Funit =
      analysis.studyId.map(Study.Id.apply) ?? { studyId =>
        sequencer.sequenceStudyWithChapter(studyId, Chapter.Id(analysis.id)) {
          case Study.WithChapter(_, chapter) =>
            val analysisWithStart =
              analysis.withDefaultStartEval(chapter.setup.variant, chapter.root.sfen.some)
            (complete ?? chapterRepo.completeServerEval(chapter)) >> {
              lila.common.Future
                .fold(chapter.root.mainline.zip(analysisWithStart.infoAdvices).toList)(Path.root) {
                  case (path, (node, (info, advOpt))) =>
                    chapter.root.nodeAt(path).flatMap { parent =>
                      analysisLine(parent, chapter.setup.variant, info) map { parent -> _ }
                    } ?? { case (parent, subTree) =>
                      chapterRepo.mergeSubTree(subTree, parent, path)(chapter)
                    } >> {
                      import BSONHandlers._
                      import Node.{ BsonFields => F }
                      val judgement = judgementUpdate(node, advOpt, complete)
                      ((info.eval.score.isDefined && node.score.isEmpty) || judgement.isDefined) ??
                        chapterRepo
                          .setNodeValues(
                            chapter,
                            path + node,
                            List(
                              F.score -> info.eval.score
                                .ifTrue {
                                  node.score.isEmpty ||
                                  advOpt.isDefined && !node.comments.hasLishogiComment
                                }
                                .flatMap(EvalScoreBSONHandler.writeOpt),
                              F.comments -> judgement
                                .map(_._1)
                                .flatMap(CommentsBSONHandler.writeOpt),
                              F.glyphs -> judgement
                                .map(_._2)
                                .flatMap(GlyphsBSONHandler.writeOpt),
                            ),
                          )
                    } inject path + node
                } void
            } >>- {
              chapterRepo.byId(Chapter.Id(analysis.id)).foreach {
                _ ?? { chapter =>
                  socket.onServerEval(
                    studyId,
                    ServerEval.Progress(
                      chapterId = chapter.id,
                      root = chapter.root,
                      analysis = toJson(chapter, analysisWithStart),
                    ),
                  )
                }
              }
            } logFailure logger
        }
      }

    // Judgement comment and glyph of a node, or None when they don't change.
    private def judgementUpdate(
        node: Node,
        advOpt: Option[lila.analyse.Advice],
        complete: Boolean,
    ): Option[(Comments, Glyphs)] = {
      val hadJudgement = node.comments.hasLishogiComment
      (complete || !hadJudgement) ?? {
        val userGlyphs =
          if (hadJudgement && node.glyphs.moveOrDrop.exists(judgementGlyphs.contains))
            node.glyphs.copy(moveOrDrop = None)
          else node.glyphs
        val userComments = Comments(node.comments.value.filterNot(_.by == Comment.Author.Lishogi))
        val updated = advOpt.fold(userComments -> userGlyphs) { adv =>
          val comment = Comment(
            Comment.Id.make,
            Comment.Text(adv.makeComment),
            Comment.Author.Lishogi,
          )
          val glyphs =
            if (userGlyphs.moveOrDrop.isDefined) userGlyphs
            else
              userGlyphs.copy(moveOrDrop = adv.judgment.glyph match {
                case g: shogi.format.Glyph.MoveOrDropAssessment => g.some
                case _                                          => none
              })
          (if (hadJudgement) node.comments.set(comment) else node.comments + comment) -> glyphs
        }
        Option.when(updated != (node.comments -> node.glyphs))(updated)
      }
    }

    private val judgementGlyphs: Set[shogi.format.Glyph] =
      lila.analyse.Advice.Judgement.all.map(_.glyph).toSet

    def postGameStudies(analysis: Analysis, complete: Boolean) =
      analysis.postGameStudies foreach { pgs =>
        apply(analysis.copy(id = pgs.chapterId, studyId = pgs.studyId.some), complete)
      }

    private def analysisLine(
        root: RootOrNode,
        variant: shogi.variant.Variant,
        info: Info,
    ): Option[Node] = {
      val variation = info.variation take 15
      val usis      = ~Usi.readList(variation).orElse(UciToUsi.readList(variation))
      shogi.Replay.positionsWhileValid(usis, root.sfen.some, variant) match {
        case (positions, error) =>
          error foreach { logger.info(_) }
          positions.drop(1).zip(usis).reverse match {
            case Nil => none
            case (p, m) :: rest =>
              rest
                .foldLeft(makeBranch(p, m)) { case (node, (p, m)) =>
                  makeBranch(p, m) addChild node
                } some
          }
      }
    }

    private def makeBranch(p: shogi.Position, usi: Usi) =
      Node(
        id = UsiCharPair(usi, p.variant),
        ply = p.plies,
        usi = usi,
        sfen = p.toSfen,
        check = p.check,
        clock = none,
        children = Node.emptyChildren,
        forceVariation = false,
      )
  }

  case class Progress(
      chapterId: Chapter.Id,
      root: Node.Root,
      analysis: JsObject,
  )

  def toJson(chapter: Chapter, analysis: Analysis) =
    lila.analyse.JsonView.bothPlayers(
      lila.analyse.Accuracy.PovLike(shogi.Sente, chapter.root.color, chapter.root.ply),
      analysis,
    )
}
