import * as domData from 'common/data';
import { update } from 'common/mini-board';
import type { Status } from 'game/interfaces';
import { makeNotation } from 'shogi/notation';
import type { Api as SgApi } from 'shogiground/api';
import type { DrawShape } from 'shogiground/draw';
import { build as makeTree, type TreeWrapper, ops as treeOps, path as treePath } from 'tree';

export class AnalyseCtrl {
  tree: TreeWrapper;
  initialPath: Tree.Path;
  path!: Tree.Path;
  nodeList!: Tree.Node[];
  node!: Tree.Node;

  groundElement: HTMLElement | undefined;

  autoScrollRequested = true;
  constructor(
    public data: AnalyseData,
    public study: StudyData | undefined,
    public redraw: () => void,
  ) {
    this.tree = makeTree(treeOps.reconstruct(this.data.treeParts));
    this.initialPath = treePath.root;

    const hashPly = Number.parseInt(location.hash.slice(1), 10);
    if (hashPly) {
      const mainline = treeOps.mainlineNodeList(this.tree.root);
      this.initialPath = treeOps.takePathWhile(mainline, n => n.ply <= hashPly);
    }

    this.jump(this.initialPath);

    this.initNotation();
  }

  jump = (path: Tree.Path): void => {
    this.path = path;
    this.nodeList = this.tree.getNodeList(path);
    this.node = treeOps.last(this.nodeList)!;
    this.autoScrollRequested = true;

    if (this.groundElement) {
      update(this.groundElement, this.node.sfen, this.node.usi);
      this.setShapes();
    }
  };

  setGround = (el: HTMLElement): void => {
    this.groundElement = el;
    domData.get<SgApi>(el, 'shogiground')?.set({ drawable: { visible: true } });
    this.setShapes();
  };

  private setShapes = (): void => {
    const sg = this.groundElement && domData.get<SgApi>(this.groundElement, 'shogiground');
    sg?.setShapes((this.node.shapes || []) as DrawShape[]);
  };

  prev = (): void => {
    this.jump(treePath.init(this.path));
  };

  next = (): void => {
    const child = this.node.children[0];
    if (child) this.jump(this.path + child.id);
  };

  first = (): void => {
    this.jump(treePath.root);
  };

  last = (): void => {
    this.jump(treePath.fromNodeList(treeOps.mainlineNodeList(this.tree.root)));
  };

  enterVariation = (): void => {
    const child = this.node.children[1];
    if (child) this.jump(this.path + child.id);
  };

  exitVariation = (): void => {
    if (this.tree.pathIsMainline(this.path)) return;
    let found: Tree.Path | undefined;
    let path = treePath.root;
    for (const n of this.nodeList.slice(1, -1)) {
      path += n.id;
      if (n.children[1]) found = path;
    }
    if (found) this.jump(found);
  };

  private initNotation = (): void => {
    const variant = this.data.game.variant.key;
    function update(node: Tree.Node, prev?: Tree.Node) {
      if (prev && node.usi && !node.notation)
        node.notation = makeNotation(prev.sfen, variant, node.usi, prev.usi);
      node.children.forEach(c => {
        update(c, node);
      });
    }
    update(this.tree.root);
  };
}

export interface AnalyseData {
  treeParts: Tree.Node[];
  game: Game;
  orientation: Color;
}

interface Game {
  id: string;
  status: Status;
  startedAtPly: number;
  startedAtStep: number;
  variant: Variant;
  winner?: Color;
  initialSfen?: string;
}

export interface StudyData {
  id: string;
  name: string;
  chapter: { id: string; setup: any };
  chapters: { id: string; name: string }[];
}
