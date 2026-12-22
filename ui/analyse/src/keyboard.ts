import { loadCssPath } from 'common/assets';
import { modal } from 'common/modal';
import spinner from 'common/spinner';
import { h, type VNode } from 'snabbdom';
import * as control from './control';
import type AnalyseCtrl from './ctrl';

export function bind(ctrl: AnalyseCtrl): void {
  if (!window.lishogi.mousetrap) return;
  const kbd = window.lishogi.mousetrap;
  const preventing = (f: () => void) => (e: MouseEvent) => {
    // the board editor in the new chapter form has its own shortcuts
    if (ctrl.study?.chapters.newForm.vm.editor) return;
    e.preventDefault();
    f();
  };
  kbd.bind(
    ['left', 'j'],
    preventing(() => {
      control.prev(ctrl);
      ctrl.redraw();
    }),
  );
  kbd.bind(
    ['shift+left', 'shift+j'],
    preventing(() => {
      control.exitVariation(ctrl);
      ctrl.redraw();
    }),
  );
  kbd.bind(
    ['right', 'k'],
    preventing(() => {
      if (!ctrl.fork.proceed()) control.next(ctrl);
      ctrl.redraw();
    }),
  );
  kbd.bind(
    ['shift+right', 'shift+k'],
    preventing(() => {
      control.enterVariation(ctrl);
      ctrl.redraw();
    }),
  );
  kbd.bind(
    ['up', '0', 'home'],
    preventing(() => {
      if (!ctrl.fork.prev()) control.first(ctrl);
      ctrl.redraw();
    }),
  );
  kbd.bind(
    ['down', '$', 'end'],
    preventing(() => {
      if (!ctrl.fork.next()) control.last(ctrl);
      ctrl.redraw();
    }),
  );
  kbd.bind(
    'shift+c',
    preventing(() => {
      ctrl.showComments = !ctrl.showComments;
      ctrl.autoScroll();
      ctrl.redraw();
    }),
  );
  kbd.bind(
    'shift+i',
    preventing(() => {
      ctrl.treeView.toggle();
      ctrl.redraw();
    }),
  );
  kbd.bind(
    'z',
    preventing(() => {
      ctrl.toggleComputer();
      ctrl.redraw();
    }),
  );

  kbd.bind(
    'space',
    preventing(() => {
      const gb = ctrl.gamebookPlay();
      if (gb) gb.onSpace();
      else if (ctrl.ceval.enabled()) ctrl.playBestMove();
      else ctrl.toggleCeval();
    }),
  );

  kbd.bind('f', preventing(ctrl.flip));
  kbd.bind(
    '?',
    preventing(() => {
      ctrl.keyboardHelp = !ctrl.keyboardHelp;
      ctrl.redraw();
    }),
  );
  kbd.bind('l', preventing(ctrl.toggleCeval));
  kbd.bind(
    'a',
    preventing(() => {
      ctrl.ceval.showAutoShapes(!ctrl.ceval.showAutoShapes());
      ctrl.setAutoShapes();
      ctrl.redraw();
    }),
  );
  kbd.bind('x', preventing(ctrl.toggleThreatMode));
  if (ctrl.study) {
    const keyToMousedown = (key: string, selector: string) => {
      kbd.bind(
        key,
        preventing(() => {
          document.querySelectorAll(selector).forEach(el => {
            el.dispatchEvent(new Event('mousedown'));
          });
        }),
      );
    };
    keyToMousedown('d', '.study__buttons .comments');
    keyToMousedown('g', '.study__buttons .glyphs');
  }
  if (!ctrl.synthetic) {
    kbd.bind(
      't',
      preventing(() => {
        // same conditions as the "To study" action menu button
        if (ctrl.study || ctrl.ongoing || !document.body.dataset.user) return;
        ctrl.studyModal(true);
        ctrl.redraw();
      }),
    );
  }
}

export function view(ctrl: AnalyseCtrl): VNode {
  return modal({
    class: 'study__modal.keyboard-help',
    onInsert(el: HTMLElement) {
      loadCssPath('analyse.keyboard');
      window.lishogi.xhr
        .text('GET', '/analysis/help', { url: { study: !!ctrl.study } })
        .then(html => {
          el.querySelector('.scrollable')!.innerHTML = html;
        });
    },
    onClose() {
      ctrl.keyboardHelp = false;
      ctrl.redraw();
    },
    content: [h('div.scrollable', spinner())],
  });
}
