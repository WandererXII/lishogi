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
import lila.hub.actorApi.shoginet.StudyChapterReply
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
    // or fails to handle it.
    // The path is saved once shoginet tells which moves get analysed:
    // an earlier request may still deliver its results, for the path it was made with.
    def apply(study: Study, chapter: Chapter, userId: User.ID)(onDeclined: => Unit): Funit =
      chapter.serverEval.fold(true) { eval =>
        !eval.done && onceEvery(chapter.id.value)
      } ?? {
        send(study, chapter, userId) recover { case e: Exception =>
          logger.warn(s"Server eval request failed for ${study.id}/${chapter.id}", e)
          StudyChapterReply.Declined
        } flatMap {
          case StudyChapterReply.Queued =>
            chapterRepo.startServerEval(chapter, currentPath(chapter))
          case StudyChapterReply.AlreadyRequested => funit
          case StudyChapterReply.Declined         => fuccess(onDeclined)
        }
      }

    private def send(study: Study, chapter: Chapter, userId: User.ID): Fu[StudyChapterReply] =
      chapter.setup.gameId
        .ifTrue(chapter.isFirstGameRootChapter)
        .fold {
          val reply = Promise[StudyChapterReply]()
          shoginet ! StudyChapterRequest(
            studyId = study.id.value,
            chapterId = chapter.id.value,
            initialSfen = chapter.root.sfen.some,
            variant = chapter.setup.variant,
            moves = chapter.root.mainline.map(_.usi).toList,
            userId = userId,
            reply = reply,
          )
          reply.future
        } { gameId =>
          val accepted = Promise[Boolean]()
          shoginet ! PostGameStudyRequest(
            userId = userId,
            gameId = gameId,
            studyId = study.id.value,
            chapterId = chapter.id.value,
            accepted = accepted,
          )
          // the moves of the game don't change
          accepted.future dmap {
            if (_) StudyChapterReply.Queued else StudyChapterReply.Declined
          }
        }
  }

  private[study] def currentPath(chapter: Chapter): Path =
    chapter.root.gameMainlinePath
      .ifTrue(chapter.isFirstGameRootChapter) | chapter.root.mainlinePath

  private[study] def analysedNodes(chapter: Chapter): Vector[(Node, Path)] =
    chapter.root.children.nodesOn(
      chapter.serverEval.flatMap(_.path) | currentPath(chapter),
    )

  private[study] def limitLines(
      root: Node.Root,
      lines: List[(RootOrNode, Option[Node])],
  ): List[Option[Node]] =
    lines
      .foldLeft(root.children.countRecursive -> List.empty[Option[Node]]) {
        case ((nbNodes, acc), (parent, line)) =>
          val newNbNodes = nbNodes + line.fold(0)(nbNewNodes(parent, _))
          // lines that already exist are kept, even above the limit
          if (newNbNodes == nbNodes || newNbNodes <= Chapter.maxNodesWithEngineLines)
            (newNbNodes, line :: acc)
          else (nbNodes, none :: acc)
      }
      ._2
      .reverse

  private def nbNewNodes(parent: RootOrNode, node: Node): Int =
    parent.children.get(node.id).fold(1 + node.children.countRecursive) { existing =>
      node.children.nodes.map(nbNewNodes(existing, _)).sum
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
            val analysed = analysedNodes(chapter)
            val parents: Vector[(RootOrNode, Path)] =
              analysed.prepended[(RootOrNode, Path)](chapter.root -> Path.root)
            val steps = parents.zip(analysed).zip(analysisWithStart.infoAdvices).toList
            val allLines = steps.map { case (((parent, _), _), (info, _)) =>
              parent -> analysisLine(parent, chapter.setup.variant, info)
            }
            val lines = limitLines(chapter.root, allLines)
            if (complete && lines.count(_.isDefined) < allLines.count(_._2.isDefined))
              logger.info(
                s"Server eval lines skipped, too many nodes ${chapter.studyId}/${chapter.id}",
              )
            (complete ?? chapterRepo.completeServerEval(chapter)) >> {
              lila.common.Future
                .fold(steps.zip(lines))(()) {
                  case (_, ((((parent, parentPath), (node, path)), (info, advOpt)), line)) =>
                    line ?? { subTree =>
                      chapterRepo.mergeSubTree(subTree, parent, parentPath)(chapter)
                    } >> {
                      import BSONHandlers._
                      import Node.{ BSONFields => F }
                      val judgement = judgementUpdate(node, advOpt, complete)
                      ((info.eval.score.isDefined && node.score.isEmpty) || judgement.isDefined) ??
                        chapterRepo
                          .setNodeValues(
                            chapter,
                            path,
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
                    }
                }
            } >>- {
              chapterRepo.byId(Chapter.Id(analysis.id)).foreach {
                _ ?? { chapter =>
                  socket.onServerEval(
                    studyId,
                    ServerEval.Progress(
                      chapterId = chapter.id,
                      root = chapter.root,
                      analysis = toJson(chapter, analysisWithStart),
                      serverEval = chapter.serverEval,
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
      serverEval: Option[Chapter.ServerEval],
  )

  def toJson(chapter: Chapter, analysis: Analysis) =
    lila.analyse.JsonView.bothPlayers(
      lila.analyse.Accuracy.PovLike(shogi.Sente, chapter.root.color, chapter.root.ply),
      analysis,
    )
}
