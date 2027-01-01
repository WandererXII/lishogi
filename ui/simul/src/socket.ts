import type SimulCtrl from './ctrl';
import type { SimulData } from './interfaces';

export interface SimulSocket {
  receive(tpe: string, data: any): void;
}

export function makeSocket(ctrl: SimulCtrl): SimulSocket {
  const handlers: any = {
    reload(data: SimulData) {
      ctrl.reload(data);
      ctrl.redraw();
    },
    sfen(e: { id: string; sfen: Sfen; lm: Usi }) {
      ctrl.setSfen(e.id, e.sfen, e.lm);
    },
    aborted: window.lishogi.reload,
    edited: window.lishogi.reload,
    hostGame(gameId: string) {
      ctrl.data.host.gameId = gameId;
      ctrl.redraw();
    },
  };

  return {
    receive(tpe: string, data: any) {
      if (handlers[tpe]) return handlers[tpe](data);
      return false;
    },
  };
}
