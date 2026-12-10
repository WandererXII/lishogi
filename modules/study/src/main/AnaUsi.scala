package lila.study

import play.api.libs.json._

import cats.data.Validated

import shogi.format.usi.Usi
import shogi.format.usi.UsiCharPair
import shogi.variant.Variant

case class AnaUsi(
    usi: Usi,
    path: String,
    chapterId: Option[String],
)

object AnaUsi {

  def node(parent: RootOrNode, usi: Usi, variant: Variant): Validated[String, Node] =
    shogi.Position(parent.sfen.some, variant)(usi) map { position =>
      Node(
        id = UsiCharPair(usi, variant),
        ply = position.plies,
        usi = usi,
        sfen = position.toSfen,
        check = position.check,
        clock = none,
        children = Node.emptyChildren,
        forceVariation = false,
      )
    }

  def parse(o: JsObject) = {
    for {
      d <- o obj "d"
      usi <- d str "usi" flatMap { u =>
        shogi.format.usi.Usi.apply(u).orElse(shogi.format.usi.UciToUsi.apply(u))
      }
      path <- d str "path"
    } yield AnaUsi(
      usi = usi,
      path = path,
      chapterId = d str "ch",
    )
  }
}
