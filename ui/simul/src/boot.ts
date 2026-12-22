import { wsConnect } from 'common/ws';
import type SimulCtrl from './ctrl';
import type { SimulOpts } from './interfaces';

export function boot(opts: SimulOpts, start: (opts: SimulOpts) => SimulCtrl): SimulCtrl {
  let ctrl: SimulCtrl | undefined;
  wsConnect(`/simul/${opts.data.id}/socket/v4`, opts.socketVersion, {
    receive: (t: string, d: any) => {
      ctrl?.socket.receive(t, d);
    },
  });
  opts.side = document.querySelector('.simul__side')!.cloneNode(true) as HTMLElement;

  ctrl = start(opts);

  return ctrl;
}
