import type RoundController from './ctrl';

const preventing = (f: () => void) => (e: MouseEvent) => {
  e.preventDefault();
  f();
};

export function prev(ctrl: RoundController): void {
  ctrl.userJumpPlyDelta(-1);
}

export function next(ctrl: RoundController): void {
  ctrl.userJumpPlyDelta(1);
}

export function init(ctrl: RoundController): void {
  const k = window.lishogi.mousetrap;
  k.bind(
    ['left', 'j'],
    preventing(() => {
      prev(ctrl);
      ctrl.redraw();
    }),
  );
  k.bind(
    ['right', 'k'],
    preventing(() => {
      next(ctrl);
      ctrl.redraw();
    }),
  );
  k.bind(
    ['up', '0', 'home'],
    preventing(() => {
      ctrl.userJumpPly(0);
      ctrl.redraw();
    }),
  );
  k.bind(
    ['down', '$', 'end'],
    preventing(() => {
      ctrl.userJumpPly(ctrl.lastNode().ply);
      ctrl.redraw();
    }),
  );
  k.bind('f', preventing(ctrl.flipNow));
  k.bind(
    'z',
    preventing(() => window.lishogi.pubsub.emit('zen')),
  );
}
