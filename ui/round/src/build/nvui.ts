import { separateTimestamp, translateMessage } from 'chat/system-message';
import * as game from 'game';
import type { Player } from 'game/interfaces';
import * as status from 'game/status';
import { i18n, i18nFormat } from 'i18n';
import { i18nPerf } from 'i18n/perf';
import { renderTimeControl } from 'nvui/clock';
import { commands } from 'nvui/command';
import { Notify } from 'nvui/notify';
import { renderSetting } from 'nvui/setting';
import {
  renderBoard,
  renderHand,
  renderMove,
  renderPieces,
  type Style,
  styleSetting,
  supportedVariant,
  validUsi,
} from 'nvui/shogi';
import { colorName } from 'shogi/color-name';
import { engineNameFromCode } from 'shogi/engine-name';
import {
  impasseInfo,
  impasseNecessaryEnteredPieces,
  impasseNecessaryGoteScore,
  impasseNecessarySenteScore,
} from 'shogi/impasse';
import { isHandicap } from 'shogiops/handicaps';
import { h, type VNode } from 'snabbdom';
import { goBerserk, renderClock } from '../clock/clock-view';
import renderCorresClock from '../corres-clock/corres-clock-view';
import type RoundController from '../ctrl';
import type { Position } from '../interfaces';
import { onInsert } from '../util';
import { moretime } from '../view/button';
import { expirationText } from '../view/expiration';
import { renderGameResult } from '../view/replay';
import { renderTableEnd, renderTablePlay, renderTableWatch } from '../view/table';

function main(redraw: Redraw) {
  const notify = new Notify(redraw);
  const moveStyle = styleSetting();
  let offers: string[] | undefined;
  let spectator = false;

  window.lishogi.pubsub.on('socket.in.message', line => {
    if (line.u !== 'lishogi') return;
    const text = separateTimestamp(line.t)[1];
    // doesn't say who made the offer, players get it from offerTexts
    if (!spectator && /^key:(takebackPropositionSent|rematchOfferSent)\b/.test(text)) return;
    notify.set(translateMessage(text));
  });
  window.lishogi.pubsub.on('round.suggestion', notify.set);

  return {
    render(ctrl: RoundController): VNode {
      const d = ctrl.data;
      const node = ctrl.node;
      const style = moveStyle.get();
      const handicap = handicapOf(d);
      const variantNope = !supportedVariant(d.game.variant.key) && i18n('nvui:variantNotSupported');
      spectator = !!d.player.spectator;
      const newOffers = offerTexts(d);
      const announced = newOffers.filter(o => offers && !offers.includes(o));
      if (announced.length) setTimeout(() => notify.set(announced.join('. ')), 0);
      offers = newOffers;
      return h(
        'div.nvui',
        {
          hook: onInsert(_ => setTimeout(() => notify.set(introText(ctrl)), 2000)),
        },
        [
          h('h1', gameText(ctrl)),
          variantNope ? h('p', variantNope) : null,
          h('h2', i18n('nvui:gameInfo')),
          ...(['sente', 'gote'] as const).map(color =>
            h('p', [
              `${i18nFormat('nvui:xPlayer', colorName(color, handicap))}: `,
              playerHtml(ctrl, ctrl.playerByColor(color)),
            ]),
          ),
          h('p', `${d.game.rated ? i18n('rated') : i18n('casual')} ${i18nPerf(d.game.perf)}`),
          d.clock ? h('p', `${i18n('clock')}: ${renderTimeControl(d.clock)}`) : null,
          h('h2', i18n('nvui:moves')),
          h(
            'p.moves',
            {
              attrs: {
                role: 'log',
                'aria-live': 'off',
              },
            },
            renderMoves(
              ctrl.mainline.slice(1),
              game.plyOffset(d),
              ctrl.data.game.variant.key,
              style,
            ),
          ),
          h('h2', i18n('nvui:pieces')),
          h('div.pieces', renderPieces(ctrl.shogiground.state.pieces, style)),
          h('h2', i18n('nvui:gameStatus')),
          h(
            'div.status',
            {
              attrs: {
                role: 'status',
                'aria-live': 'assertive',
                'aria-atomic': 'true',
              },
            },
            [
              d.game.status.id === status.ids.started
                ? i18n('nvui:playing')
                : renderGameResult(ctrl),
            ],
          ),
          h('h2', i18n('nvui:lastMove')),
          h(
            'p.lastMove',
            {
              attrs: {
                'aria-live': 'assertive',
                'aria-atomic': 'true',
              },
            },
            renderMove(node.usi, node.sfen, ctrl.data.game.variant.key, style),
          ),
          ...(ctrl.isPlaying()
            ? [
                h('h2', i18n('nvui:moveForm')),
                h(
                  'form',
                  {
                    hook: onInsert(el => {
                      const form = el as HTMLFormElement;
                      const input = form.querySelector<HTMLInputElement>('.move')!;
                      input.value = '';
                      input.focus();
                      form.addEventListener(
                        'submit',
                        onSubmit(ctrl, notify.set, moveStyle.get, input),
                      );
                    }),
                  },
                  [
                    h('label', [
                      d.player.color === d.game.player ? i18n('nvui:yourMove') : i18n('waiting'),
                      h('input.move', {
                        attrs: {
                          name: 'move',
                          type: 'text',
                          autocomplete: 'off',
                          autofocus: true,
                        },
                      }),
                    ]),
                  ],
                ),
              ]
            : []),
          h('h2', i18n('nvui:yourClock')),
          h('div.botc', [anyClock(ctrl, 'bottom'), expiration(ctrl, 'bottom', notify.set)]),
          h('h2', i18n('nvui:opponentClock')),
          h('div.topc', [anyClock(ctrl, 'top'), expiration(ctrl, 'top', notify.set)]),
          notify.render(),
          h('h2', i18n('nvui:actions')),
          goBerserk(ctrl),
          moretime(ctrl),
          ...(ctrl.data.player.spectator
            ? renderTableWatch(ctrl)
            : game.playableEvenPaused(ctrl.data)
              ? renderTablePlay(ctrl)
              : renderTableEnd(ctrl)),
          ctrl.impasseHelp ? renderImpasse(ctrl) : null,
          h('h2', [i18n('nvui:board'), ' & ', i18n('nvui:hands')]),
          h(
            'pre.hand',
            renderHand(
              'top',
              ctrl.data.player.color,
              ctrl.shogiground.state.hands.handMap,
              ctrl.data.game.variant.key,
              style,
            ),
          ),
          h(
            'pre.board',
            renderBoard(
              ctrl.shogiground.state.pieces,
              ctrl.data.player.color,
              ctrl.data.game.variant.key,
              style,
            ),
          ),
          h(
            'pre.hand',
            renderHand(
              'bottom',
              ctrl.data.player.color,
              ctrl.shogiground.state.hands.handMap,
              ctrl.data.game.variant.key,
              style,
            ),
          ),
          h('h2', i18n('settings:settings')),
          h('label', [i18n('notationSystem'), renderSetting(moveStyle, ctrl.redraw)]),
          ...(ctrl.isPlaying()
            ? [
                h('h2', i18n('nvui:commands')),
                h('p', [
                  i18n('nvui:typeInMoveInput'),
                  h('br'),
                  `c: ${i18n('nvui:readClocks')}`,
                  h('br'),
                  `l: ${i18n('nvui:readLastMove')}`,
                  h('br'),
                  commands.piece.help(),
                  h('br'),
                  commands.scan.help(),
                  h('br'),
                  `abort: ${i18n('nvui:commandAbort')}`,
                  h('br'),
                  `resign: ${i18n('nvui:commandResign')}`,
                  h('br'),
                  ...(ctrl.showDrawButton() ? [`draw: ${i18n('nvui:commandDraw')}`, h('br')] : []),
                  `takeback: ${i18n('nvui:commandTakeback')}`,
                  h('br'),
                ]),
              ]
            : []),
        ],
      );
    },
  };
}

function offerTexts(d: RoundController['data']): string[] {
  if (d.player.spectator) return [];
  return [
    d.opponent.proposingTakeback && i18n('yourOpponentProposesATakeback'),
    d.player.proposingTakeback && i18n('takebackPropositionSent'),
    d.opponent.offeringRematch && i18n('yourOpponentWantsToPlayANewGameWithYou'),
    d.player.offeringRematch && i18n('rematchOfferSent'),
  ].filter((t): t is string => !!t);
}

function handicapOf(d: RoundController['data']): boolean {
  return isHandicap({ rules: d.game.variant.key, sfen: d.game.initialSfen });
}

function onSubmit(
  ctrl: RoundController,
  notify: (txt: string) => void,
  style: () => Style,
  input: HTMLInputElement,
) {
  return (e: SubmitEvent) => {
    e.preventDefault();
    let command = input.value.trim();
    if (!command) return;

    if (isShortCommand(command)) command = `/${command}`;
    if (command[0] === '/') onCommand(ctrl, notify, command.slice(1), style());
    else {
      const d = ctrl.data;
      if (!game.isPlayerTurn(d)) notify(i18n('nvui:notYourTurn'));
      else {
        if (ctrl.replaying()) ctrl.userJumpToEnd();
        const usi = validUsi(command, ctrl.node.sfen, d.game.variant.key);
        if (usi) ctrl.sendUsiData({ u: usi });
        else if (!supportedVariant(d.game.variant.key)) notify(i18n('nvui:variantNotSupported'));
        else notify(i18nFormat('nvui:invalidMoveX', command));
      }
    }
    input.value = '';
  };
}

const shortCommands = [
  'c',
  'clock',
  'l',
  'last',
  'abort',
  'resign',
  'draw',
  'takeback',
  'p',
  's',
  'scan',
  'o',
  'opponent',
];

function isShortCommand(input: string): boolean {
  return shortCommands.includes(input.split(' ')[0].toLowerCase());
}

const textOf = (selector: string) => document.querySelector(selector)?.textContent ?? '';

function clickOn(selector: string): boolean {
  const button = document.querySelector<HTMLButtonElement>(selector);
  if (!button || button.disabled) return false;
  button.click();
  return true;
}

const buttonCommands: Record<string, string> = {
  abort: '.nvui button.abort',
  resign: '.nvui button.resign',
  draw: '.nvui button.draw-yes',
  takeback: '.nvui button.takeback-yes',
};

function onCommand(ctrl: RoundController, notify: (txt: string) => void, c: string, style: Style) {
  const lowered = c.toLowerCase();
  if (lowered == 'c' || lowered == 'clock')
    notify(`${textOf('.nvui .botc')}, ${textOf('.nvui .topc')}`);
  else if (lowered == 'l' || lowered == 'last')
    notify(textOf('.lastMove') || i18n('initialPosition'));
  else if (buttonCommands[lowered]) {
    if (!clickOn(buttonCommands[lowered])) notify(i18nFormat('nvui:invalidCommandX', c));
  } else if (lowered == 'o' || lowered == 'opponent') notify(playerText(ctrl, ctrl.data.opponent));
  else {
    const pieces = ctrl.shogiground.state.pieces;
    const hands = ctrl.shogiground.state.hands.handMap;
    notify(
      commands.piece.apply(c, pieces, hands, style) ||
        commands.scan.apply(c, pieces, style, ctrl.data.game.variant.key) ||
        i18nFormat('nvui:invalidCommandX', c),
    );
  }
}

function renderImpasse(ctrl: RoundController): VNode | null {
  const d = ctrl.data;
  const info = impasseInfo(d.game.variant.key, ctrl.lastNode().sfen, d.game.initialSfen);
  if (!info) return null;
  const yesNo = (b: boolean) => (b ? i18n('yes') : i18n('no'));
  return h('div.impasse', [
    h('h2', i18n('impasse')),
    ...(['sente', 'gote'] as const).map(color => {
      const c = info[color];
      const score = color === 'sente' ? impasseNecessarySenteScore : impasseNecessaryGoteScore;
      return h(
        'p',
        `${colorName(color, handicapOf(d))}: ${i18n('enteringKing')}: ${yesNo(c.king)}. ${i18n('invadingPieces')}: ${c.nbOfPieces}/${impasseNecessaryEnteredPieces}. ${i18n('totalImpasseValue')}: ${c.pieceValue}/${score}.`,
      );
    }),
  ]);
}

function anyClock(ctrl: RoundController, position: Position) {
  const d = ctrl.data;
  const player = ctrl.playerAt(position);
  return (
    (ctrl.clock && renderClock(ctrl, player, position)) ||
    (d.correspondence &&
      renderCorresClock(ctrl.corresClock!, player.color, position, d.game.player)) ||
    undefined
  );
}

function expiration(ctrl: RoundController, position: Position, notify: (txt: string) => void) {
  if (ctrl.playerAt(position).color !== ctrl.data.game.player) return;
  const text = expirationText(ctrl, () => notify(expirationText(ctrl)!));
  return text && h('span.deadline', { attrs: { role: 'timer' } }, `, ${text}`);
}

function renderMoves(nodes: Tree.Node[], offset: number, variant: VariantKey, style: Style) {
  const res: Array<string | VNode> = [];
  nodes.forEach(n => {
    res.push(`${n.ply - offset} ${renderMove(n.usi, n.sfen, variant, style)}, `);
    if (n.ply % 2 === 0) res.push(h('br'));
  });
  return res;
}

function playerHtml(ctrl: RoundController, player: Player) {
  if (player.ai) return engineNameFromCode(player.aiCode, player.ai);
  const d = ctrl.data;
  const user = player.user;
  const perf = user ? user.perfs[d.game.perf] : null;
  const rating = player.rating ? player.rating : perf?.rating;
  const rd = player.ratingDiff;
  const ratingDiff = rd ? (rd > 0 ? `+${rd}` : rd < 0 ? `−${-rd}` : '') : '';
  return user
    ? h('span', [
        h(
          'a',
          {
            attrs: { href: `/@/${user.username}` },
          },
          user.title ? `${user.title} ${user.username}` : user.username,
        ),
        rating ? ` ${rating}` : '',
        ` ${ratingDiff}`,
      ])
    : i18n('anonymousUser');
}

function playerText(ctrl: RoundController, player: Player) {
  if (player.ai) return engineNameFromCode(player.aiCode, player.ai);
  const d = ctrl.data;
  const user = player.user;
  const perf = user ? user.perfs[d.game.perf] : null;
  const rating = player.rating ? player.rating : perf?.rating;
  if (!user) return i18n('anonymousUser');
  const name = user.title ? `${user.title} ${user.username}` : user.username;
  return rating ? i18nFormat('nvui:xRatedY', name, rating) : name;
}

function introText(ctrl: RoundController) {
  const deadline = game.isPlayerTurn(ctrl.data) && expirationText(ctrl);
  return [
    gameText(ctrl),
    deadline,
    !supportedVariant(ctrl.data.game.variant.key) && i18n('nvui:variantNotSupported'),
  ]
    .filter(Boolean)
    .join('. ');
}

function gameText(ctrl: RoundController) {
  const d = ctrl.data;
  return [
    d.game.status.id === status.ids.started
      ? ctrl.isPlaying()
        ? `${i18nFormat('youPlayAsX', colorName(d.player.color, handicapOf(d)))}.`
        : i18n('nvui:spectating')
      : status.paused(d)
        ? i18n('nvui:gamePaused')
        : `${i18n('gameOver')}.`,
    d.game.rated ? i18n('rated') : i18n('casual'),
    d.clock ? `${renderTimeControl(d.clock)},` : '',
    `${i18nPerf(d.game.perf)}.`,
    i18nFormat('gameAgainstX', playerText(ctrl, ctrl.data.opponent)),
  ].join(' ');
}

window.lishogi.registerModule(__bundlename__, main);
