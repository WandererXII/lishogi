package lila.round

import org.joda.time.DateTime
import org.specs2.mutable.Specification

import shogi.format.usi.Usi

import lila.analyse.Accuracy
import lila.analyse.Analysis
import lila.analyse.Info
import lila.game.Game
import lila.game.Player
import lila.game.Pov
import lila.game.Source
import lila.tree.Eval
import lila.tree.Eval.Cp

class TreeBuilderRootTest extends Specification {

  val moves = List("7g7f", "3c3d", "2g2f").flatMap(Usi.apply)

  // standard position without gote's left lance, sente to move at step 1
  val customSfen =
    shogi.format.forsyth.Sfen("1nsgkgsnl/1r5b1/ppppppppp/9/9/9/PPPPPPPPP/1B5R1/LNSGKGSNL b - 1")

  val game: Game = makeGame(None)

  val customGame: Game = makeGame(customSfen.some)

  def makeGame(initialSfen: Option[shogi.format.forsyth.Sfen]): Game = {
    val start = initialSfen.fold(shogi.Position(shogi.variant.Standard))(
      _.toPosition(shogi.variant.Standard).get,
    )
    val pos = moves.foldLeft(start) { (p, u) =>
      p(u).toOption.get
    }
    Game
      .make(
        position = pos,
        initialSfen = initialSfen,
        sentePlayer = Player.make(shogi.Sente),
        gotePlayer = Player.make(shogi.Gote),
        mode = shogi.Mode.Casual,
        proMode = false,
        source = Source.Ai,
        notationImport = None,
      )
      .sloppy
  }

  def analysis(infos: List[Info], startEval: Option[Eval] = None, startPly: Int = 0) =
    Analysis(
      id = game.id,
      studyId = None,
      postGameStudies = Set.empty,
      infos = infos,
      startPly = startPly,
      uid = None,
      by = None,
      date = DateTime.now,
      startEval = startEval,
    )

  def eval(cp: Int) = Eval(Some(Cp(cp)), None, None)

  // first move is a blunder, engine preferred 2g2f 8c8d
  val blunderInfos = List(
    Info(1, eval(-900), List("2g2f", "8c8d")),
    Info(2, eval(-900)),
    Info(3, eval(-900)),
  )

  "TreeBuilder root" should {
    "use the stored start eval" in {
      val root = TreeBuilder(game, analysis(blunderInfos, eval(30).some).some, JsonView.WithFlags())
      root.eval must_== eval(30).some
    }
    "use the default start eval for a standard start when none is stored" in {
      val a    = analysis(blunderInfos).withDefaultStartEval(game)
      val root = TreeBuilder(game, a.some, JsonView.WithFlags())
      root.eval must_== Some(Eval.initial)
      root.eval must_!= root.children.head.eval
    }
    "custom sfen at ply 0 without stored start eval: no root eval, no first move advice" in {
      customGame.position.startedAtPly must_== 0
      customGame.initialSfen must beSome
      val a = analysis(blunderInfos).withDefaultStartEval(customGame)
      a.startInfo must beNone
      a.advices must beEmpty
      // only the move 3 diff, none for move 1
      Accuracy.diffsList(Pov(customGame, shogi.Sente), a) must_== List(0)
      val root = TreeBuilder(customGame, a.some, JsonView.WithFlags())
      root.eval must beNone
      root.children.size must_== 1
    }
    "custom sfen at ply 0 with stored start eval: used" in {
      val a    = analysis(blunderInfos, eval(-900).some).withDefaultStartEval(customGame)
      val root = TreeBuilder(customGame, a.some, JsonView.WithFlags())
      root.eval must_== eval(-900).some
      a.advices must beEmpty
    }
    "have no eval when the start eval is unknown" in {
      val infos = blunderInfos.map(i => i.copy(ply = i.ply + 4))
      val a     = analysis(infos, startPly = 4)
      a.startInfo must beNone
      val root = TreeBuilder(game, a.some, JsonView.WithFlags())
      root.eval must beNone
    }
    "add the first move's best line as a comp child of the root" in {
      val a = analysis(blunderInfos).withDefaultStartEval(game)
      a.advices.map(_.ply) must contain(1)
      val root = TreeBuilder(game, a.some, JsonView.WithFlags())
      root.children.size must_== 2
      root.children.head.comp must beFalse
      root.children.head.usi.usi must_== "7g7f"
      val comp = root.children(1)
      comp.comp must beTrue
      comp.usi.usi must_== "2g2f"
      comp.ply must_== 1
      comp.children.map(_.usi.usi) must_== List("8c8d")
    }
    "add no root child without a first move advice" in {
      val infos = List(Info(1, eval(40)), Info(2, eval(40)), Info(3, eval(40)))
      val root  = TreeBuilder(game, analysis(infos).some, JsonView.WithFlags())
      root.children.size must_== 1
    }
    "no analysis: no root eval, no root comp child" in {
      val root = TreeBuilder(game, None, JsonView.WithFlags())
      root.eval must beNone
      root.children.size must_== 1
    }
  }
}
