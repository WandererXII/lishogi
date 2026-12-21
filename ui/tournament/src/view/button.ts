import { icons } from 'common/icons';
import { bind, type MaybeVNode } from 'common/snabbdom';
import { i18n } from 'i18n';
import { h } from 'snabbdom';
import type TournamentController from '../ctrl';
import { isIn } from '../tournament';

function orJoinSpinner(ctrl: TournamentController, f: () => MaybeVNode): MaybeVNode {
  return ctrl.joinSpinner ? h('i.ddloader') : f();
}

function withdraw(ctrl: TournamentController): MaybeVNode {
  return orJoinSpinner(ctrl, () => {
    const candidate = ctrl.data.isCandidate;
    const pause = ctrl.data.isStarted && !candidate;
    const title = pause ? i18n('pause') : i18n('withdraw');
    const useTitle = !candidate && !ctrl.isCreator();

    if (pause && !ctrl.isArena()) return;
    const button = h(
      'button.fbt',
      {
        attrs: {
          title: title,
          'data-icon': pause ? icons.pause : icons.surrender,
        },
        class: {
          withdraw: !pause,
        },
        hook: bind('click', ctrl.withdraw, ctrl.redraw),
      },
      useTitle ? h('span', title) : undefined,
    );
    if (candidate) return h('div.waiting', [h('span', i18n('waitingForApproval')), button]);
    else return button;
  });
}

function join(ctrl: TournamentController): MaybeVNode {
  return orJoinSpinner(ctrl, () => {
    const askToJoin = ctrl.data.candidatesOnly && !ctrl.data.me;
    const delay = ctrl.data.me?.pauseDelay;
    // the server lets existing players back in even when full or closed
    const blocked = !ctrl.data.me && (ctrl.data.isFull || ctrl.data.isClosed);
    const joinable =
      ctrl.data.verdicts.accepted &&
      !delay &&
      !ctrl.data.isBot &&
      !blocked &&
      !(askToJoin && ctrl.data.candidatesFull);
    const highlightable = joinable && !ctrl.isCreator();
    const button = h(
      `button.fbt.text${highlightable ? '.highlight' : ''}`,
      {
        attrs: {
          disabled: !joinable,
          'data-icon': blocked ? icons.cancel : icons.play,
        },
        hook: bind(
          'click',
          _ => {
            if (ctrl.data.private && !ctrl.data.me) {
              const p = prompt(i18n('password'));
              if (p !== null) ctrl.join(p);
            } else ctrl.join();
          },
          ctrl.redraw,
        ),
      },
      askToJoin
        ? i18n('askToJoin')
        : blocked && ctrl.data.isFull
          ? 'Full'
          : blocked
            ? i18n('tourClosed')
            : i18n('join'),
    );
    return delay
      ? h(
          'div.delay-wrap',
          {
            attrs: { title: 'Waiting to be able to re-join the tournament' },
          },
          [
            h(
              'div.delay',
              {
                hook: {
                  insert(vnode) {
                    const el = vnode.elm as HTMLElement;
                    el.style.animation = `tour-delay ${delay}s linear`;
                    setTimeout(() => {
                      if (el.isConnected && ctrl.data.me?.pauseDelay) {
                        ctrl.data.me.pauseDelay = 0;
                        ctrl.redraw();
                      }
                    }, delay * 1000);
                  },
                },
              },
              button,
            ),
          ],
        )
      : button;
  });
}

export function joinWithdraw(ctrl: TournamentController): MaybeVNode {
  if (!ctrl.opts.userId) {
    if (ctrl.data.isFinished) return undefined;
    else
      return h(
        'a.fbt.text.highlight',
        {
          attrs: {
            href: `/login?referrer=${window.location.pathname}`,
            'data-icon': icons.play,
          },
        },
        i18n('signIn'),
      );
  } else {
    if (ctrl.data.isDenied) return h('div.fbt.denied', i18n('denied'));
    else if (!ctrl.data.isFinished)
      return isIn(ctrl) || ctrl.data.isCandidate ? withdraw(ctrl) : join(ctrl);
    else return undefined;
  }
}
