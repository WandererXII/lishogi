package lila.activity

import org.specs2.mutable.Specification

import shogi.Gote
import shogi.Sente
import shogi.Status

import lila.game.LightGame
import lila.game.LightPov
import lila.game.Player

class CorresScoreTest extends Specification {

  import model._

  def win(
      id: String,
      before: Int,
      after: Int,
      variant: shogi.variant.Variant = shogi.variant.Standard,
  ) = {
    val me = Player(
      id = "me01",
      color = Sente,
      userId = "me".some,
      rating = before.some,
      ratingDiff = (after - before).some,
      isWinner = true.some,
    )
    val op = Player(id = "op01", color = Gote, userId = "op".some, isWinner = false.some)
    LightPov(LightGame(id, me, op, Status.Resign, variant), Sente)
  }

  "corres score" should {
    "chronological rating progress" in {
      val older = win("g1", 1500, 1510)
      val newer = win("g2", 1510, 1525)
      // as stored in corres.end: newest first, then reversed by the read api
      val score = Score.make(List(newer, older).reverse)
      score.win must_== 2
      score.rp must_== Some(RatingProg(Rating(1500), Rating(1525)))
    }
  }
}
