import { loadCssPath } from 'common/assets';
import { icons } from 'common/icons';
import { richHTML } from 'common/rich-text';
import { bind, dataIcon } from 'common/snabbdom';
import { i18n, i18nFormatCapitalized } from 'i18n';
import { colorName } from 'shogi/color-name';
import { h, type VNode } from 'snabbdom';
import { iconTag } from '../../util';
import type GamebookPlayCtrl from './gamebook-play-ctrl';
import type { Feedback, State } from './gamebook-play-ctrl';

const defaultComments: Record<Feedback, string> = {
  play: i18n('study:playQuestion'),
  good: i18n('goodMove'),
  bad: i18n('mistake'),
  end: i18n('learn:goldComplete'), // why not
};

const mascots: Record<VariantKey, string> = {
  standard: 'kitsune',
  minishogi: 'orizuru',
  chushogi: 'tortoise',
  annanshogi: 'koi',
  kyotoshogi: 'heron',
  checkshogi: 'dragonfly',
  dobutsu: 'rabbit',
};

export function render(ctrl: GamebookPlayCtrl): VNode {
  const state = ctrl.state;
  const comment = state.comment || defaultComments[state.feedback];

  return h(
    'div.gamebook',
    {
      hook: {
        insert: _ => loadCssPath('analyse.gamebook.play'),
      },
    },
    [
      comment
        ? h(
            'div.comment',
            {
              class: { hinted: state.showHint },
            },
            [h('div.content', { hook: richHTML(comment) }), hintZone(ctrl)],
          )
        : undefined,
      h('div.floor', [
        renderFeedback(ctrl, state),
        h(`div.mascot.${mascots[ctrl.root.data.game.variant.key]}`),
      ]),
    ],
  );
}

function hintZone(ctrl: GamebookPlayCtrl) {
  const state = ctrl.state;
  const clickHook = () => ({
    hook: bind('click', ctrl.hint, ctrl.redraw),
  });
  if (state.showHint)
    return h('div', clickHook(), [h('div.hint', { hook: richHTML(state.hint!) })]);
  if (state.hint) return h('a.hint', clickHook(), i18n('getAHint'));
  return undefined;
}

function renderFeedback(ctrl: GamebookPlayCtrl, state: State) {
  const fb = state.feedback;
  const color = ctrl.root.turnColor();
  if (fb === 'bad')
    return h(
      `div.feedback.act.bad${state.comment ? '.com.rubber-band' : ''}`,
      {
        hook: bind('click', ctrl.retry),
      },
      [iconTag(icons.reload), h('span', i18n('retry'))],
    );
  if (fb === 'good' && state.comment)
    return h(
      'div.feedback.act.good.com.rubber-band',
      {
        hook: bind('click', ctrl.next),
      },
      [h('span.text', { attrs: dataIcon(icons.play) }, i18n('next')), h('kbd', '<space>')],
    );
  if (fb === 'end') return renderEnd(ctrl);
  return h(
    `div.feedback.info.${fb}${state.init ? '.init' : ''}`,
    h(
      'div',
      fb === 'play'
        ? [
            h('div.instruction', [
              h('div.title', [h(`i.color-icon.${color}.text`), h('strong', i18n('yourTurn'))]),
              h(
                'em',
                i18nFormatCapitalized(
                  'puzzle:findTheBestMoveForX',
                  colorName(color, ctrl.root.isHandicap()),
                ),
              ),
            ]),
          ]
        : [i18n('goodMove')],
    ),
  );
}

function renderEnd(ctrl: GamebookPlayCtrl) {
  const study = ctrl.root.study!;
  const nextChapter = study.nextChapter();
  return h('div.feedback.end', [
    nextChapter
      ? h(
          'a.next.text',
          {
            attrs: dataIcon(icons.play),
            hook: bind('click', () => study.setChapter(nextChapter.id)),
          },
          i18n('next'),
        )
      : undefined,
    h(
      'a.retry',
      {
        attrs: dataIcon(icons.reload),
        hook: bind('click', () => ctrl.root.userJump(''), ctrl.redraw),
      },
      i18n('storm:playAgain'),
    ),
    h(
      'a.analyse',
      {
        attrs: dataIcon(icons.microscope),
        hook: bind('click', () => study.setGamebookOverride('analyse'), ctrl.redraw),
      },
      i18n('analyse'),
    ),
  ]);
}
