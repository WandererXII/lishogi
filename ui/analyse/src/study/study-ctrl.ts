import { prop } from 'common/common';
import throttle from 'common/throttle';
import { debounce } from 'common/timings';
import { i18n } from 'i18n';
import { makeNotation } from 'shogi/notation';
import type { Config } from 'shogiground/config';
import { ops as treeOps, path as treePath } from 'tree';
import type AnalyseCtrl from '../ctrl';
import { CommentForm } from './comment-form';
import { DescriptionCtrl } from './description';
import GamebookPlayCtrl from './gamebook/gamebook-play-ctrl';
import type {
  ReloadData,
  StudyChapterMeta,
  StudyCtrl,
  StudyData,
  StudyVm,
  TagTypes,
  ToolTab,
} from './interfaces';
import { MultiBoardCtrl } from './multi-board';
import { ctrl as notifCtrl } from './notif';
import { ServerEval } from './server-eval';
import { ctrl as chapterCtrl } from './study-chapters';
import { type StudyFormCtrl, ctrl as studyFormCtrl } from './study-form';
import { type GlyphCtrl, ctrl as glyphFormCtrl } from './study-glyph';
import { ctrl as memberCtrl } from './study-members';
import { ctrl as shareCtrl } from './study-share';
import { ctrl as tagsCtrl } from './study-tags';
import * as xhr from './study-xhr';
import { type TopicsCtrl, ctrl as topicsCtrl } from './topics';

const li = window.lishogi;

// data.position.path represents the server state
// ctrl.path is the client state
export default function (data: StudyData, ctrl: AnalyseCtrl, tagTypes: TagTypes): StudyCtrl {
  const send = ctrl.socket.send;
  const redraw = ctrl.redraw;

  const vm: StudyVm = (() => {
    const isManualChapter = data.chapter.id !== data.position.chapterId;
    const sticked = data.features.sticky && !ctrl.plyRequested && !isManualChapter;
    return {
      loading: false,
      toolTab: prop<ToolTab>('study'),
      chapterId: sticked ? data.position.chapterId : data.chapter.id,
      // path is at ctrl.path
      mode: {
        sticky: sticked,
        write: true,
      },
      // how many events missed because sync=off
      behind: 0,
      // how stale is the study
      updatedAt: Date.now() - data.secondsSinceUpdate * 1000,
      gamebookOverride: undefined,
    };
  })();

  const notif = notifCtrl(redraw);

  const members = memberCtrl({
    initDict: data.members,
    myId: ctrl.opts.userId,
    ownerId: data.ownerId,
    send,
    tab: vm.toolTab,
    notif,
    onBecomingContributor() {
      vm.mode.write = true;
    },
    adminMember: !!data.adminMember,
    redraw,
  });

  const noPalantir = !!data.noPalantir;

  const chapters = chapterCtrl(
    data.chapters,
    send,
    (chapterId: string) => xhr.chapterConfig(data.id, chapterId),
    ctrl,
  );

  function currentChapter(): StudyChapterMeta {
    return chapters.get(vm.chapterId)!;
  }
  function isChapterOwner() {
    return ctrl.opts.userId === data.chapter.ownerId;
  }

  const multiBoard = new MultiBoardCtrl(data.id, redraw);

  const form: StudyFormCtrl = studyFormCtrl(
    (d, isNew) => {
      vm.mode.sticky = d.sticky === 'true';
      send('editStudy', d);
      if (
        isNew &&
        data.chapter.setup.variant.key === 'standard' &&
        ctrl.mainline.length === 1 &&
        !data.chapter.setup.fromSfen
      )
        chapters.newForm.openInitial();
    },
    () => data,
    redraw,
  );

  function isWriting(): boolean {
    return vm.mode.write && !isGamebookPlay();
  }

  function makeChange(t: string, d: any): boolean {
    if (isWriting()) {
      send(t, d);
      return true;
    }
    vm.mode.sticky = false;
    return vm.mode.sticky;
  }

  const commentForm: CommentForm = new CommentForm(ctrl);
  const glyphForm: GlyphCtrl = glyphFormCtrl(ctrl);
  const tags = tagsCtrl(ctrl, () => data.chapter, tagTypes);
  const chapterDesc = new DescriptionCtrl(
    data.chapter.description,
    t => {
      data.chapter.description = t;
      if (vm.mode.write) send('descChapter', { id: data.chapter.id, desc: t });
    },
    redraw,
  );

  const serverEval = new ServerEval(ctrl, () => data.chapter.id);

  const topics: TopicsCtrl = topicsCtrl(
    topics => send('setTopics', topics),
    () => data.topics || [],
    redraw,
  );

  function addChapterId(req: any) {
    req.ch = data.chapter.id;
    return req;
  }

  function isGamebookPlay() {
    return (
      data.chapter.gamebook &&
      vm.gamebookOverride !== 'analyse' &&
      (vm.gamebookOverride === 'play' || !members.canContribute())
    );
  }

  if (vm.mode.sticky && !isGamebookPlay()) {
    ctrl.userJump(data.position.path);
  } else if (ctrl.path && !members.canContribute()) {
    // the url can ask for a hidden move
    const conceal = data.chapter.conceal;
    if (isGamebookPlay()) ctrl.userJump(treePath.root);
    else if (conceal !== undefined && !isChapterOwner())
      ctrl.userJump(treeOps.takePathWhile(ctrl.nodeList, n => n.ply <= conceal));
  }

  function configureAnalysis() {
    const canContribute = members.canContribute();
    // unwrite if member lost privileges
    vm.mode.write = vm.mode.write && canContribute;
    li.pubsub.emit('chat.writeable', data.features.chat);
    li.pubsub.emit('chat.permissions', {
      local: canContribute,
      localProtected: Object.keys(members.dict()), // members can't be timed out locally
    });
    li.pubsub.emit('palantir.toggle', data.features.chat && !!members.myMember() && !noPalantir);
    const computer: boolean =
      !isGamebookPlay() && !!(data.chapter.features.computer || data.chapter.practice);
    if (!computer) {
      ctrl.getCeval().stop();
      ctrl.getCeval().enabled(false);
      ctrl.threatMode(false);
      ctrl.practice = undefined;
    }
    ctrl.getCeval().allowed(computer);
  }
  configureAnalysis();

  function configurePractice() {
    if (data.chapter.practice) ctrl.restartPractice();
  }

  function onReload(d: ReloadData) {
    const s = d.study!;

    if (ctrl.practice && data.chapter.practice && !s.chapter.practice) ctrl.togglePractice();

    const prevPath = ctrl.path;
    const sameChapter = data.chapter.id === s.chapter.id;
    vm.mode.sticky =
      (vm.mode.sticky && s.features.sticky) || (!data.features.sticky && s.features.sticky);
    if (vm.mode.sticky) vm.behind = 0;
    const keys: (keyof StudyData)[] = [
      'position',
      'name',
      'icon',
      'lang',
      'visibility',
      'features',
      'settings',
      'chapter',
      'likes',
      'liked',
      'description',
    ];
    keys.forEach(key => {
      (data as any)[key] = s[key];
    });
    chapterDesc.set(data.chapter.description);
    document.title = data.name;
    members.dict(s.members);
    chapters.list(s.chapters);
    ctrl.flipped = false;
    if (s.postGameStudy) ctrl.setOrientation();

    const merge = !vm.mode.write && sameChapter;
    ctrl.reloadData(d.analysis, merge);
    if (vm.gamebookOverride !== 'play' || !data.chapter.gamebook) vm.gamebookOverride = undefined;
    configureAnalysis();
    vm.loading = false;
    vm.chapterId = data.chapter.id;

    instanciateGamebookPlay();

    let nextPath: Tree.Path;

    if (vm.mode.sticky) {
      nextPath =
        (vm.justSetChapterId === vm.chapterId && chapters.localPaths[vm.chapterId]) ||
        data.position.path;
    } else {
      nextPath = sameChapter ? prevPath : chapters.localPaths[vm.chapterId] || treePath.root;
    }

    // path could be gone (because of subtree deletion), go as far as possible
    ctrl.userJump(ctrl.tree.longestValidPath(nextPath));

    updateUrl(data.chapter.id);
    vm.justSetChapterId = undefined;

    configurePractice();
    serverEval.reset();
    commentForm.onSetPath(data.chapter.id, ctrl.path, ctrl.node);

    redraw();
    ctrl.startCeval();
  }

  // chapter of the last reload asked for, undefined for the synced one
  let wantedChapterId: string | undefined;
  let lastRequest = 0;
  let lastLoaded = 0;

  const throttledReload = throttle(700, () => {
    vm.loading = true;
    const chapterId = vm.mode.sticky ? undefined : vm.chapterId;
    wantedChapterId = chapterId;
    const request = ++lastRequest;
    const stale = () => request < lastLoaded || chapterId !== wantedChapterId;
    return xhr.reload('study', data.id, chapterId).then(
      d => {
        if (stale()) return;
        lastLoaded = request;
        onReload(d);
        // sync was just turned on, the synced chapter can be another one
        if (chapterId && vm.mode.sticky && data.position.chapterId !== data.chapter.id) xhrReload();
      },
      () => {
        if (!stale()) li.reload();
      },
    );
  });

  function xhrReload() {
    wantedChapterId = vm.mode.sticky ? undefined : vm.chapterId;
    throttledReload();
  }

  const onSetPath = throttle(300, (path: Tree.Path, ch: string) => {
    if (vm.mode.sticky && ch === data.chapter.id && path !== data.position.path)
      makeChange('setPath', { path, ch });
  });

  if (members.canContribute()) form.openIfNew();

  const currentNode = () => ctrl.node;
  const onMainline = () => ctrl.tree.pathIsMainline(ctrl.path);

  const share = shareCtrl(data, currentChapter, currentNode, onMainline, redraw, ctrl.plyOffset);

  function updateUrl(chapterId: string) {
    window.history.replaceState(null, '', `/study/${data.id}/${chapterId}`);
  }
  updateUrl(data.chapter.id);

  let gamebookPlay: GamebookPlayCtrl | undefined;

  function instanciateGamebookPlay() {
    if (!isGamebookPlay()) {
      gamebookPlay = undefined;
      return;
    }
    vm.mode.sticky = false;
    if (gamebookPlay && gamebookPlay.chapterId === data.chapter.id) return;
    gamebookPlay = new GamebookPlayCtrl(ctrl, data.chapter.id, redraw);
  }
  instanciateGamebookPlay();

  function mutateSgConfig(config: Config) {
    config.drawable!.onChange = (shapes: Tree.Shape[]) => {
      if (vm.mode.write) {
        ctrl.tree.setShapes(shapes, ctrl.path);
        makeChange(
          'shapes',
          addChapterId({
            path: ctrl.path,
            shapes,
          }),
        );
      }
      gamebookPlay?.onShapeChange(shapes);
    };
  }

  function wrongChapter(serverData: any) {
    if (serverData.p.chapterId !== data.chapter.id) {
      // sticky should really be on the same chapter,
      // and a chapter being loaded may have been read before this change
      if ((vm.mode.sticky && serverData.sticky) || serverData.p.chapterId === vm.chapterId)
        xhrReload();
      return true;
    }
    return undefined;
  }

  // after a remote change of the tree
  function refreshCursor() {
    const path = ctrl.tree.longestValidPath(ctrl.path);
    if (path !== ctrl.path) ctrl.userJump(path);
    else {
      ctrl.jump(path);
      gamebookPlay?.onJump();
    }
  }

  function setMemberActive(who?: { u: string }) {
    who && members.setActive(who.u);
    vm.updatedAt = Date.now();
  }

  function canJumpTo(path: Tree.Path): boolean {
    if (gamebookPlay) return gamebookPlay.canJumpTo(path);
    const conceal = data.chapter.conceal;
    if (conceal === undefined || isChapterOwner()) return true;
    if (treePath.contains(ctrl.path, path)) return true; // can always go back
    const lastMain = ctrl.tree.lastMainlineNode(path);
    if (lastMain.ply > conceal) return false;
    return (
      members.canContribute() ||
      ctrl.tree.pathIsMainline(path) ||
      (!ctrl.onMainline && treePath.contains(path, ctrl.path)) ||
      lastMain.children[0].ply <= conceal // variations are hidden along with the main move
    );
  }

  const likeToggler = debounce(() => send('like', { liked: data.liked }), 1000);

  const socketHandlers: Record<string, any> = {
    path(d: any) {
      const position = d.p;
      const who = d.w;
      setMemberActive(who);
      if (!vm.mode.sticky) {
        vm.behind++;
        return redraw();
      }
      if (position.chapterId !== data.position.chapterId || !ctrl.tree.pathExists(position.path)) {
        return xhrReload();
      }
      data.position.path = position.path;
      if (who && who.s === li.sri) return;
      ctrl.userJump(position.path);
      redraw();
    },
    addNode(d: any) {
      const position = d.p;
      const node = d.n;
      const who = d.w;
      const sticky = d.s;
      const parent = ctrl.tree.nodeAtPath(position.path);
      if (node.usi) {
        node.notation = makeNotation(parent.sfen, ctrl.data.game.variant.key, node.usi, parent.usi);
        node.capture =
          (parent.sfen.split(' ')[0].match(/[a-z]/gi) || []).length >
          (node.sfen.split(' ')[0].match(/[a-z]/gi) || []).length;
      }

      setMemberActive(who);
      if (vm.toolTab() == 'multiBoard') multiBoard.addNode(d.p, d.n);
      if (sticky && !vm.mode.sticky) vm.behind++;
      if (wrongChapter(d)) {
        if (sticky && !vm.mode.sticky) redraw();
        return;
      }
      if (sticky && who && who.s === li.sri) {
        data.position.path = position.path + node.id;
        return;
      }
      const newPath = ctrl.tree.addNode(node, position.path);
      if (!newPath) return xhrReload();
      if (sticky) data.position.path = newPath;
      if (
        (sticky && vm.mode.sticky) ||
        (position.path === ctrl.path && position.path === treePath.fromNodeList(ctrl.mainline))
      )
        ctrl.jump(newPath);
      else ctrl.mainline = treeOps.mainlineNodeList(ctrl.tree.root);
      redraw();
    },
    deleteNode(d: any) {
      const position = d.p;
      const who = d.w;
      setMemberActive(who);
      if (wrongChapter(d)) return;
      // deleter already has it done
      if (who && who.s === li.sri) return;
      if (!ctrl.tree.pathExists(d.p.path)) return xhrReload();
      ctrl.tree.deleteNodeAt(position.path);
      refreshCursor();
      redraw();
    },
    promote(d: any) {
      const position = d.p;
      const who = d.w;
      setMemberActive(who);
      if (wrongChapter(d)) return;
      if (who && who.s === li.sri) return;
      if (!ctrl.tree.pathExists(d.p.path)) return xhrReload();
      ctrl.tree.promoteAt(position.path, d.toMainline);
      refreshCursor();
      redraw();
    },
    reload: xhrReload,
    changeChapter(d: any) {
      setMemberActive(d.w);
      if (!vm.mode.sticky) vm.behind++;
      data.position = d.p;
      if (vm.mode.sticky) xhrReload();
      else redraw();
    },
    updateChapter(d: any) {
      setMemberActive(d.w);
      xhrReload();
    },
    descChapter(d: any) {
      setMemberActive(d.w);
      if (d.w && d.w.s === li.sri) return;
      if (data.chapter.id === d.chapterId) {
        data.chapter.description = d.desc;
        chapterDesc.set(d.desc);
      }
      redraw();
    },
    setTopics(d: any) {
      setMemberActive(d.w);
      data.topics = d.topics;
      redraw();
    },
    addChapter(d: any) {
      setMemberActive(d.w);
      if (d.s && !vm.mode.sticky) vm.behind++;
      if (d.s) data.position = d.p;
      else if (d.w && d.w.s === li.sri) {
        vm.mode.write = true;
        vm.chapterId = d.p.chapterId;
      }
      xhrReload();
    },
    members(d: any) {
      const wasMember = !!members.myMember();
      members.update(d);
      // kicked or left: this page must stop receiving the private study's updates
      if (wasMember && !members.myMember() && data.visibility === 'private') return li.reload();
      configureAnalysis();
      redraw();
    },
    chapters(d: any) {
      chapters.list(d);
      if (!currentChapter()) {
        vm.chapterId = d[0].id;
        if (!vm.mode.sticky) xhrReload();
      }
      redraw();
    },
    shapes(d: any) {
      const position = d.p;
      const who = d.w;
      setMemberActive(who);
      if (wrongChapter(d)) return;
      if (who && who.s === li.sri) return;
      ctrl.tree.setShapes(d.s, position.path);
      if (ctrl.path === position.path) ctrl.setShapes(d.s);
      redraw();
    },
    validationError(d: any) {
      alert(d.error);
    },
    serverEvalDeclined(d: { chapterId: string }) {
      if (d.chapterId !== data.chapter.id) return;
      serverEval.reset();
      redraw();
      alert(i18n('study:analysisRequestDeclined'));
    },
    setComment(d: any) {
      const position = d.p;
      const who = d.w;
      setMemberActive(who);
      if (wrongChapter(d)) return;
      ctrl.tree.setCommentAt(d.c, position.path);
      redraw();
    },
    setGamebook(d: any) {
      const position = d.p;
      const who = d.w;
      setMemberActive(who);
      if (wrongChapter(d)) return;
      if (who && who.s === li.sri) return;
      ctrl.tree.updateAt(position.path, node => {
        // edited in place: keeps the shapes added by gamebook play
        node.gamebook = node.gamebook || {};
        node.gamebook.deviation = d.g.deviation;
        node.gamebook.hint = d.g.hint;
      });
      if (ctrl.path === position.path) gamebookPlay?.onGamebookChange();
      redraw();
    },
    setTags(d: any) {
      setMemberActive(d.w);
      if (wrongChapter({ p: d })) return;
      data.chapter.tags = d.tags;
      redraw();
    },
    deleteComment(d: any) {
      const position = d.p;
      const who = d.w;
      setMemberActive(who);
      if (wrongChapter(d)) return;
      ctrl.tree.deleteCommentAt(d.id, position.path);
      redraw();
    },
    glyphs(d: any) {
      const position = d.p;
      const who = d.w;
      setMemberActive(who);
      if (wrongChapter(d)) return;
      ctrl.tree.setGlyphsAt(d.g, position.path);
      if (ctrl.path === position.path) ctrl.setAutoShapes();
      redraw();
    },
    clock(d: any) {
      const position = d.p;
      const who = d.w;
      setMemberActive(who);
      if (wrongChapter(d)) return;
      ctrl.tree.setClockAt(d.c ?? undefined, position.path);
      redraw();
    },
    forceVariation(d: any) {
      const position = d.p;
      const who = d.w;
      setMemberActive(who);
      if (wrongChapter(d)) return;
      ctrl.tree.forceVariationAt(position.path, d.force);
      redraw();
    },
    conceal(d: any) {
      if (wrongChapter(d)) return;
      data.chapter.conceal = d.ply ?? undefined;
      redraw();
    },
    liking(d: any) {
      data.likes = d.l.likes;
      if (d.w && d.w.s === li.sri) data.liked = d.l.me;
      redraw();
    },
    following_onlines: members.inviteForm.setFollowings,
    following_leaves: members.inviteForm.delFollowing,
    following_enters: members.inviteForm.addFollowing,
    crowd(d: any) {
      members.setSpectators(d.users);
    },
    rematchOffer(d: any) {
      if (data.postGameStudy) {
        if (d.by) data.postGameStudy.rematches[d.by as Color] = true;
        else data.postGameStudy.rematches.sente = data.postGameStudy.rematches.gote = false;
      }
      redraw();
    },
    rematch(d: any) {
      window.lishogi.redirect(d.g);
    },
    error(msg: string) {
      alert(msg);
    },
  };

  return {
    data,
    form,
    members,
    chapters,
    notif,
    commentForm,
    glyphForm,
    serverEval,
    share,
    tags,
    chapterDesc,
    topics,
    vm,
    multiBoard,
    isUpdatedRecently() {
      return Date.now() - vm.updatedAt < 300 * 1000;
    },
    toggleLike() {
      if (!ctrl.opts.userId) {
        if (confirm(i18n('youNeedAnAccountToDoThat'))) location.href = '/signup';
        return;
      }
      data.liked = !data.liked;
      redraw();
      likeToggler();
    },
    currentChapter,
    isChapterOwner,
    canJumpTo,
    isRevealed: path => members.canContribute() || canJumpTo(path),
    onJump() {
      if (gamebookPlay) gamebookPlay.onJump();
      else chapters.localPaths[data.chapter.id] = ctrl.path; // don't remember position on gamebook
    },
    setPath(path, node) {
      onSetPath(path, data.chapter.id);
      commentForm.onSetPath(data.chapter.id, path, node);
    },
    deleteNode(path) {
      makeChange(
        'deleteNode',
        addChapterId({
          path,
          jumpTo: ctrl.path,
        }),
      );
    },
    promote(path, toMainline) {
      makeChange(
        'promote',
        addChapterId({
          toMainline,
          path,
        }),
      );
    },
    forceVariation(path, force) {
      makeChange(
        'forceVariation',
        addChapterId({
          force,
          path,
        }),
      );
    },
    setChapter(id, force) {
      const alreadySet = id === vm.chapterId && !force;
      if (alreadySet) return;
      if (!vm.mode.sticky || !makeChange('setChapter', id)) {
        vm.mode.sticky = false;
        if (!vm.behind) vm.behind = 1;
        vm.chapterId = id;
        xhrReload();
      }
      vm.loading = true;
      vm.nextChapterId = id;
      vm.justSetChapterId = id;
      redraw();
    },
    toggleSticky() {
      vm.mode.sticky = !vm.mode.sticky && data.features.sticky;
      xhrReload();
    },
    toggleWrite() {
      vm.mode.write = !vm.mode.write && members.canContribute();
      xhrReload();
    },
    isWriting,
    makeChange,
    userJump: ctrl.userJump,
    gamebookPlay: () => gamebookPlay,
    nextChapter(): StudyChapterMeta | undefined {
      const list = chapters.list();
      const index = list.findIndex(c => c.id === data.chapter.id);
      return index < 0 ? undefined : list[index + 1];
    },
    setGamebookOverride(o) {
      vm.gamebookOverride = o;
      instanciateGamebookPlay();
      configureAnalysis();
      ctrl.userJump(ctrl.path);
      if (!o) xhrReload();
    },
    mutateSgConfig,
    onPremoveSet() {
      if (gamebookPlay) gamebookPlay.onPremoveSet();
    },
    redraw,
    socketHandler: (t: string, d: any) => {
      const handler = socketHandlers[t];
      if (handler) {
        handler(d);
        return true;
      }
      return false;
    },
  };
}
