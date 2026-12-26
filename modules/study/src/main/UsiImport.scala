package lila.study

import cats.data.Validated

import shogi.format.forsyth.Sfen
import shogi.format.usi.Usi
import shogi.variant.Variant

case class UsiImport(root: Node.Root, variant: Variant, fromSfen: Boolean)

object UsiImport {

  // `startpos moves ...` or `sfen <sfen> moves ...`, the moves being optional
  def apply(line: String, variant: Variant): Validated[String, UsiImport] = {
    val (start, moves) = line.trim.split("""\s+""").toList.dropWhile("position" ==).span("moves" !=)
    for {
      sfen <- (start match {
        case List("startpos")                  => variant.initialSfen.some
        case "sfen" :: words if words.nonEmpty => Sfen.clean(words mkString " ").some
        case _                                 => none
      }) toValid "Invalid position"
      init <- sfen
        .toPosition(variant)
        .filter(_.valid(strict = false)) toValid "Invalid position"
      usis <- Usi.readList(moves drop 1) toValid "Invalid moves"
      root <- makeRoot(init, usis take NotationImport.maxDepth)
    } yield UsiImport(root, variant, fromSfen = !sfen.initialOf(variant))
  }

  private def makeRoot(init: shogi.Position, usis: List[Usi]): Validated[String, Node.Root] =
    shogi.Replay.positionsWhileValid(usis, init.toSfen.some, init.variant) match {
      case (_, Some(error)) => Validated.invalid(error)
      case (positions, None) =>
        val root = Node.Root(
          ply = init.plies,
          sfen = init.toSfen,
          check = init.check,
          gameMainline = none,
          children = Node.emptyChildren,
        )
        Validated.valid(GameToRoot.line(positions.drop(1) zip usis).fold(root)(root.addChild))
    }
}
