import { i18n } from 'i18n';
import { attributesModule, classModule, init, type VNode } from 'snabbdom';
import makeCtrl from '../ctrl';
import type { ChallengeData, ChallengeOpts, Ctrl } from '../interfaces';
import { loaded } from '../view';

const patch = init([classModule, attributesModule]);

function main(opts: ChallengeOpts): {
  update: (d: ChallengeData) => void;
  reload: () => void;
  retry: () => void;
} {
  const element = document.getElementById('challenge-app')!;

  let vnode: VNode;
  let ctrl: Ctrl;

  function redraw() {
    vnode = patch(vnode || element, loaded(ctrl));
  }

  // every snapshot is complete, so a response older than the last snapshot is dropped
  let seq = 0;
  let requested = 0;

  function update(d: ChallengeData) {
    seq++;
    if (ctrl) ctrl.update(d);
    else {
      ctrl = makeCtrl(opts, d, redraw);
      element.innerHTML = '';
    }
    redraw();
  }

  function reload() {
    const id = ++seq;
    requested = id;
    window.lishogi.xhr
      .json('GET', '/challenge')
      .then(
        d => {
          if (id === seq) update(d);
        },
        () => {
          if (id === seq) window.lishogi.announce({ msg: i18n('failedToLoadChallenges') });
        },
      )
      .finally(() => {
        if (requested === id) requested = 0;
      });
  }

  if (opts.data) update(opts.data);
  else reload();

  return {
    update,
    reload,
    retry: () => {
      if (!ctrl && !requested) reload();
    },
  };
}

window.lishogi.registerModule(__bundlename__, main);
