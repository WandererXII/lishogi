import { icons } from 'common/icons';
import { i18n, i18nPluralSame } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type SimulCtrl from '../ctrl';

// where the simul stands for the viewer, before it starts
export default function (ctrl: SimulCtrl): VNode {
  const nbAccepted = ctrl.accepted().length;
  const nbWaiting = ctrl.candidates().length;

  if (ctrl.createdByMe())
    return nbAccepted < 2
      ? bar(icons.infoCircle, i18n('simulAcceptTwoPlayers'), i18n('simulNewPlayersAppearBelow'))
      : bar(
          icons.correct,
          i18nPluralSame('simulReadyWithNbPlayers', nbAccepted),
          nbWaiting
            ? i18nPluralSame('simulNbWaitingForAnswer', nbWaiting)
            : i18n('simulEveryoneAccepted'),
          true,
        );
  if (ctrl.acceptedContainsMe())
    return bar(icons.correct, i18n('simulYouAreIn'), i18n('simulYouAreInHint'), true);
  if (ctrl.applicantsContainsMe())
    return bar(icons.clock, i18n('simulWaitingForHostToAccept'), i18n('simulHostChooses'));
  return bar(
    icons.clock,
    i18n('simulWaitingForHostToStart'),
    ctrl.data.isFull || ctrl.teamBlock() ? undefined : i18n('simulJoinUntilThen'),
  );
}

export const startedWithoutMe = (): VNode =>
  h('div.simul__left-out', [
    h('strong', i18n('simulStartedWithoutYou')),
    h('small', i18n('simulStartedWithoutYouHint')),
  ]);

const bar = (icon: string, title: string, hint?: string, good = false) =>
  h('div.simul__bar.status', { class: { good }, attrs: { 'data-icon': icon } }, [
    h('div', [h('strong', title), hint ? h('small', hint) : undefined]),
  ]);
