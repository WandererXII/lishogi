package lila.study

import cats.data.Validated

import shogi.format.Glyphs
import shogi.format.ParsedNotation
import shogi.format.ParsedStep
import shogi.format.Tags
import shogi.format.usi.Usi
import shogi.format.usi.UsiCharPair

import lila.common.LightUser
import lila.game.Game
import lila.importer.ImportData
import lila.importer.Preprocessed
import lila.tree.Node.Comment
import lila.tree.Node.Comments
import lila.tree.Node.Shapes

object NotationImport {

  case class Result(
      root: Node.Root,
      variant: shogi.variant.Variant,
      tags: Tags,
      endStatus: Option[Chapter.EndStatus],
  )

  // same limit as the game import form, instead of parsing only the beginning
  private def preprocess(notation: String): Validated[String, Preprocessed] =
    if (ImportData tooLong notation) Validated.invalid(s"Maximum length is ${ImportData.maxLength}")
    else ImportData(notation, analyse = none).preprocess(user = none)

  def apply(notation: String, contributors: List[LightUser]): Validated[String, Result] =
    preprocess(notation).map { case Preprocessed(game, setup, parsedNotation) =>
      val annotator = findAnnotator(parsedNotation, contributors)
      parseComments(parsedNotation.initialPosition.comments, annotator) match {
        case (shapes, comments) =>
          val root = Node.Root(
            ply = setup.plies,
            sfen = game.initialSfen | game.variant.initialSfen,
            check = setup.check,
            shapes = shapes,
            comments = comments,
            glyphs = Glyphs.empty,
            clock = lila.game.clock.NotationClock.config(parsedNotation.tags).map(_.limit),
            gameMainline = none,
            children = mergeDuplicates {
              val variations =
                makeVariations(parsedNotation.parsedSteps.value, setup, annotator, depth = 0)
              makeNode(
                prev = setup,
                parsedSteps = parsedNotation.parsedSteps.value,
                annotator = annotator,
                depth = 0,
              ).fold(variations)(_ :: variations).toVector
            },
          )
          val endStatus: Option[Chapter.EndStatus] = (game.finished option game.status).map {
            status =>
              Chapter.EndStatus(
                status = status,
                winner = game.winnerColor,
              )
          }
          Result(
            root = root,
            variant = game.variant,
            tags = StudyTags(parsedNotation.tags), // tags in studies are kif format even for CSA
            endStatus = endStatus,
          )
      }
    }

  def userAnalysis(notation: String): Validated[String, (Game, Node.Root, Tags)] =
    preprocess(notation).map { case Preprocessed(game, setup, parsedNotation) =>
      val annotator = findAnnotator(parsedNotation, Nil)
      parseComments(parsedNotation.initialPosition.comments, annotator) match {
        case (shapes, comments) =>
          val root = Node.Root(
            ply = setup.plies,
            sfen = game.initialSfen | game.variant.initialSfen,
            check = setup.check,
            shapes = shapes,
            comments = comments,
            glyphs = Glyphs.empty,
            clock = lila.game.clock.NotationClock.config(parsedNotation.tags).map(_.limit),
            gameMainline = none,
            children = mergeDuplicates {
              val variations =
                makeVariations(parsedNotation.parsedSteps.value, setup, annotator, depth = 0)
              makeNode(
                prev = setup,
                parsedSteps = parsedNotation.parsedSteps.value,
                annotator = annotator,
                depth = 0,
              ).fold(variations)(_ :: variations).toVector
            },
          )
          (game withId "synthetic", root, parsedNotation.tags)
      }
    }

  private def findAnnotator(
      notation: ParsedNotation,
      contributors: List[LightUser],
  ): Option[Comment.Author] =
    notation tags "annotator" map { a =>
      val lowered = a.toLowerCase
      contributors.find { c =>
        lowered.split(" ").contains(c.id) || lowered.endsWith(s"/${c.id}")
      } map { c =>
        Comment.Author.User(c.id, c.name)
      } getOrElse Comment.Author.External(a)
    }

  private def makeVariations(
      parsedSteps: List[ParsedStep],
      position: shogi.Position,
      annotator: Option[Comment.Author],
      depth: Int,
  ) =
    parsedSteps.headOption.?? {
      _.metas.variations.flatMap { variation =>
        makeNode(position, variation.value, annotator, depth)
      }
    }

  private def parseComments(
      comments: List[String],
      annotator: Option[Comment.Author],
  ): (Shapes, Comments) =
    comments.reverse.foldLeft((Shapes(Nil), Comments(Nil))) { case ((shapes, comments), txt) =>
      CommentParser(txt) match {
        case CommentParser.ParsedComment(s, str) =>
          (
            (shapes ++ s),
            (str.trim match {
              case "" => comments
              case com =>
                comments + Comment(
                  Comment.Id.make,
                  Comment.Text(com),
                  annotator | Comment.Author.Unknown,
                )
            }),
          )
      }
    }

  // Longer lines are cut: merging, storing and serializing the tree recurse once per move
  private[study] val maxDepth = 700

  // depth: number of moves before this line.
  // Loops over the line and recurses only into variations, so that long lines can't overflow the stack
  private def makeNode(
      prev: shogi.Position,
      parsedSteps: List[ParsedStep],
      annotator: Option[Comment.Author],
      depth: Int,
  ): Option[Node] = {
    // childless nodes with the variations that follow them, last one first
    @scala.annotation.tailrec
    def line(
        prev: shogi.Position,
        parsedSteps: List[ParsedStep],
        depth: Int,
        acc: List[(Node, List[Node])],
    ): List[(Node, List[Node])] =
      parsedSteps match {
        case parsedStep :: rest if depth < maxDepth =>
          // illegal step; stop here.
          val next = prev(parsedStep).toOption.flatMap { game =>
            game.history.lastUsi.map(game -> toNode(game, _, parsedStep, annotator))
          }
          next match {
            case Some((game, node)) =>
              val variations = makeVariations(rest, game, annotator, depth + 1)
              line(game, rest, depth + 1, (node, variations) :: acc)
            case None => acc
          }
        case _ => acc
      }

    line(prev, parsedSteps, depth, Nil).foldLeft(none[Node]) { case (next, (node, variations)) =>
      node.copy(children = mergeDuplicates((next.toList ::: variations).toVector)).some
    }
  }

  private def toNode(
      game: shogi.Position,
      usi: Usi,
      parsedStep: ParsedStep,
      annotator: Option[Comment.Author],
  ): Node =
    parseComments(parsedStep.metas.comments, annotator) match {
      case (shapes, comments) =>
        Node(
          id = UsiCharPair(usi, game.variant),
          ply = game.plies,
          usi = usi,
          sfen = game.toSfen,
          check = game.check,
          shapes = shapes,
          comments = comments,
          glyphs = parsedStep.metas.glyphs,
          // Normally we store time remaining after turn,
          // which is pretty useless with byo...
          // for imports we are gonna store time spent on this step
          clock = parsedStep.metas.timeSpent.map(d => lila.common.Centis.ofMillis(d.toMillis)),
          children = Node.emptyChildren,
          forceVariation = false,
        )
    }

  // a variation can start with the same move as the main line or another variation
  // unlike Children.addNode, keeps the order of the moves, so that the main move stays first
  private def mergeDuplicates(nodes: Vector[Node]): Node.Children = {
    // few stack frames per move: a repeated line is merged recursively
    @scala.annotation.tailrec
    def go(rest: List[Node], merged: Vector[Node]): Vector[Node] =
      rest match {
        case Nil => merged
        case node :: others =>
          val index = merged.indexWhere(_.id == node.id)
          if (index < 0) go(others, merged :+ node)
          else {
            val prev     = merged(index)
            val children = mergeDuplicates(prev.children.nodes ++ node.children.nodes)
            val both = prev
              .merge(node.withoutChildren)
              .copy(
                glyphs = node.glyphs merge prev.glyphs,
                clock = prev.clock orElse node.clock,
                children = children,
              )
            go(others, merged.updated(index, both))
          }
      }
    Node.Children(go(nodes.toList, Vector.empty))
  }
}
