package lila.storm

import cats.data.NonEmptyList

import shogi.format.forsyth.Sfen
import shogi.format.usi.Usi

import lila.puzzle.Puzzle

// sfen has the solver to move and line is the whole solution;
// game puzzles are read with their initial (opponent) move already played,
// that move is kept as lastUsi to be shown as the last move
case class StormPuzzle(
    id: Puzzle.Id,
    sfen: Sfen,
    line: NonEmptyList[Usi],
    rating: Int,
    lastUsi: Option[Usi],
)
