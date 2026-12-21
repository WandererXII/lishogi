import { ops as treeOps } from 'tree';
import type AnalyseCtrl from './ctrl';
import type { ServerEvalData } from './interfaces';

interface Handlers {
  [key: string]: any; // #TODO
}

interface Req {
  [key: string]: any; // #TODO
}

export interface Socket {
  send: Socket.Send;
  receive(type: string, data: any): boolean;
  sendAnaUsi(req: Req): void;
}

export function make(send: Socket.Send, ctrl: AnalyseCtrl): Socket {
  let anaUsiTimeout: number | undefined;

  // forecast mode: reload when opponent moves
  if (ctrl.data.forecast)
    setTimeout(() => {
      send('startWatching', ctrl.data.game.id);
    }, 1000);

  // chapter on the board, vm.chapterId is already the next one while it loads
  function currentChapterId(): string | undefined {
    return ctrl.study?.data.chapter.id;
  }

  function addStudyData(req: any, isWrite = false): void {
    const c = currentChapterId();
    if (c) {
      req.ch = c;
      if (isWrite) {
        if (ctrl.study!.isWriting()) {
          if (!ctrl.study!.vm.mode.sticky) req.sticky = false;
        } else req.write = false;
      }
    }
  }

  const handlers: Handlers = {
    node(data: any) {
      clearTimeout(anaUsiTimeout);
      const ch = currentChapterId();
      // no strict equality here!
      if (data.ch == ch && ctrl.study?.vm.chapterId === ch) ctrl.addNode(data.node, data.path);
      else console.log('socket handler node got wrong chapter id', data);
    },
    stepFailure() {
      clearTimeout(anaUsiTimeout);
      ctrl.reset();
    },
    sfen(e: any) {
      if (
        ctrl.forecast &&
        e.id === ctrl.data.game.id &&
        treeOps.last(ctrl.mainline)!.sfen.indexOf(e.sfen) !== 0
      ) {
        ctrl.forecast.reloadToLastPly();
      }
    },
    analysisProgress(data: ServerEvalData) {
      ctrl.mergeAnalysisData(data);
    },
    evalHit(e: Tree.CloudEvalHit) {
      ctrl.evalCache.onCloudEval(e);
    },
    rematchOffer(by: Color | null) {
      ctrl.offeringRematch = by === ctrl.data.player.color;
      ctrl.redraw();
    },
    crowd(d: any) {
      ctrl.evalCache.upgradable((d.watchers ?? d).nb > 2);
      if ('sente' in d) {
        ctrl.onlineUsers = [ctrl.data.player, ctrl.data.opponent].flatMap(p =>
          d[p.color] && p.user ? [p.user.username] : [],
        );
        ctrl.redraw();
      }
    },
  };

  function withoutStandardVariant(obj: any) {
    if (obj.variant === 'standard') delete obj.variant;
  }

  function sendAnaUsi(req: any) {
    withoutStandardVariant(req);
    addStudyData(req, true);
    sendWithRetry(req);
  }

  function sendWithRetry(req: any) {
    clearTimeout(anaUsiTimeout);
    send('anaUsi', req);
    anaUsiTimeout = setTimeout(() => {
      // don't pull synced members back to a chapter that was left
      if (ctrl.study && (!ctrl.study.vm.mode.sticky || req.ch !== currentChapterId()))
        req.sticky = false;
      sendWithRetry(req);
    }, 3000);
  }

  return {
    receive(type: string, data: any): boolean {
      const handler = handlers[type];
      if (handler) handler(data);
      return !!ctrl.study && ctrl.study.socketHandler(type, data);
    },
    sendAnaUsi,
    send,
  };
}
