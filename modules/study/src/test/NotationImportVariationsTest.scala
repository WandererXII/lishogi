package lila.study

import org.specs2.mutable.Specification

class NotationImportVariationsTest extends Specification {

  private def show(children: Node.Children): String =
    children.nodes
      .map(n => if (n.children.nodes.isEmpty) n.usi.usi else s"${n.usi.usi}(${show(n.children)})")
      .mkString(" ")

  private def importRoot(kif: String): Node.Root = {
    val root = NotationImport(kif, Nil).toOption.get.root
    // both entry points build the same tree
    show(NotationImport.userAnalysis(kif).toOption.get._2.children) must_== show(root.children)
    root
  }

  private val main = "1 ７六歩(77)\n2 ３四歩(33)\n3 ２六歩(27)\n"

  "imported variations" should {
    "continue under the main move they repeat" in {
      val root = importRoot(
        main + "*main\n4 ４四歩(43)\n\n変化：3手\n3 ２六歩(27)\n*variation\n4 ８四歩(83)\n5 ２五歩(26)\n",
      )
      show(root.children) must_== "7g7f(3c3d(2g2f(4c4d 8c8d(2f2e))))"
      root.mainline(2).comments.value.map(_.text.value) must_== List("main", "variation")
    }
    "keep the main line first when the variation repeats several main moves" in {
      val root = importRoot(
        main + "4 ４四歩(43)\n5 ２五歩(26)\n\n変化：3手\n3 ２六歩(27)\n4 ４四歩(43)\n5 ９六歩(97)\n",
      )
      show(root.children) must_== "7g7f(3c3d(2g2f(4c4d(2f2e 9g9f))))"
    }
    "keep the main line when it ends before the variation" in {
      show(
        importRoot(main + "\n変化：3手\n3 ２六歩(27)\n4 ８四歩(83)\n").children,
      ) must_== "7g7f(3c3d(2g2f(8c8d)))"
    }
    "be merged at the root" in {
      show(
        importRoot(
          main + "\n変化：1手\n1 ７六歩(77)\n2 ８四歩(83)\n\n変化：1手\n1 ２六歩(27)\n",
        ).children,
      ) must_== "7g7f(3c3d(2g2f) 8c8d) 2g2f"
    }
    "be merged with each other" in {
      val root = importRoot(
        main + "\n変化：2手\n2 ８四歩(83)\n*one\n3 ２六歩(27)\n\n変化：2手\n2 ４四歩(43)\n\n変化：2手\n2 ８四歩(83)\n*two\n3 ９六歩(97)\n",
      )
      show(root.children) must beMatching(
        "7g7f\\(3c3d\\(2g2f\\) (8c8d\\((2g2f 9g9f|9g9f 2g2f)\\) 4c4d|4c4d 8c8d\\((2g2f 9g9f|9g9f 2g2f)\\))\\)",
      )
      root.children.first.get.children.nodes
        .find(_.usi.usi == "8c8d")
        .get
        .comments
        .value
        .map(_.text.value) must containTheSameElementsAs(List("one", "two"))
    }
    "keep the main move's time and fill missing ones" in {
      val root = importRoot(
        "1 ７六歩(77) (0:05/0:0:05)\n2 ３四歩(33)\n\n変化：1手\n1 ７六歩(77) (0:09/0:0:09)\n2 ３四歩(33) (0:07/0:0:07)\n",
      )
      show(root.children) must_== "7g7f(3c3d)"
      root.mainline.map(_.clock.map(_.centis)) must_== Vector(Some(500), Some(700))
    }
    "survive a store and read round trip" in {
      val root = importRoot(
        main + "4 ４四歩(43)\n\n変化：3手\n3 ２六歩(27)\n*c\n4 ８四歩(83)\n\n変化：1手\n1 ７六歩(77)\n*d\n2 ８四歩(83)\n",
      )
      val read = BSONHandlers.NodeRootBSONHandler
        .readTry(BSONHandlers.NodeRootBSONHandler.writeTry(root).get)
        .get
      show(read.children) must_== show(root.children)
      def texts(r: Node.Root) = r.mainline.map(_.comments.value.map(_.text.value))
      texts(read) must_== texts(root)
    }
  }
}
