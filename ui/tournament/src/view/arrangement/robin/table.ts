import { icons } from 'common/icons';
import { bind, type MaybeVNode } from 'common/snabbdom';
import { ids } from 'game/status';
import { i18n, i18nFormat } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type TournamentController from '../../../ctrl';
import type { Arrangement, ArrangementPlayer } from '../../../interfaces';
import { isIn } from '../../../tournament';
import { arrangementFinished, rankCell, player as renderPlayer } from '../../util';
import { type RobinScroll, robinScroll } from './scroll';

type Result = 'win' | 'draw' | 'loss' | 'playing' | 'scheduled';

let scroll: RobinScroll | undefined;

function result(arr: Arrangement | undefined, userId: string): Result | undefined {
  if (!arr) return;
  if (arr.winner) return arr.winner === userId ? 'win' : 'loss';
  if (arrangementFinished(arr)) return 'draw';
  if (arr.status === ids.started) return 'playing';
  if (arr.scheduledAt) return 'scheduled';
  return;
}

function tableClick(ctrl: TournamentController): (e: Event) => void {
  return (e: Event) => {
    const key = (e.target as HTMLElement).closest('td')?.dataset.key;
    if (key) ctrl.showArrangement(ctrl.findOrCreateArrangement(key));
  };
}

// rows are highlighted with css, columns can't be
function columnHover(wrap: HTMLElement): void {
  const body = wrap.querySelector<HTMLElement>('.r-table__body')!;
  let current = -1;
  const highlight = (index: number) => {
    if (index === current) return;
    current = index;
    wrap.querySelectorAll('.hovered').forEach(el => {
      el.classList.remove('hovered');
    });
    if (index >= 0)
      wrap.querySelectorAll('tr').forEach(tr => {
        tr.children[index]?.classList.add('hovered');
      });
  };
  body.addEventListener('mouseover', e => {
    const td = (e.target as HTMLElement).closest('td');
    highlight(td?.classList.contains('game') ? td.cellIndex : -1);
  });
  body.addEventListener('mouseleave', () => highlight(-1));
}

function points(ctrl: TournamentController, res: Result, arr: Arrangement): string | undefined {
  const points = arr.points || ctrl.defaultArrangementPoints;
  if (res === 'win') return `${points.w}`;
  if (res === 'draw') return `${points.d}`;
  if (res === 'loss') return `${points.l}`;
  return;
}

function canPlay(ctrl: TournamentController): boolean {
  return isIn(ctrl) && !!ctrl.data.isStarted && !ctrl.data.isFinished;
}

function gameCell(
  ctrl: TournamentController,
  player: ArrangementPlayer,
  opponent: ArrangementPlayer,
  arrangements: Map<string, Arrangement>,
): VNode {
  const id = ctrl.makeRobinId([player.id, opponent.id]);
  if (!id) return h('td.game.same');

  const arr = arrangements.get(id);
  const res = result(arr, player.id);
  const open = !res && player.id === ctrl.opts.userId && !opponent.kicked && canPlay(ctrl);

  let title = i18nFormat('xVsY', player.name, opponent.name);
  let icon: string | undefined;
  if (res === 'playing') {
    title += ` - ${i18n('playingRightNow')}`;
    icon = icons.play;
  } else if (res === 'scheduled') {
    title += ` - ${new Date(arr!.scheduledAt!).toLocaleString()}`;
    icon = icons.clock;
  } else if (open) {
    title += ` - ${i18n('challengeToPlay')}`;
    icon = icons.challenge;
  }

  return h(
    'td.game',
    {
      attrs: { title, 'data-key': id, 'data-icon': icon || false },
      class: {
        win: res === 'win',
        loss: res === 'loss',
        draw: res === 'draw',
        playing: res === 'playing',
        scheduled: res === 'scheduled',
        open,
      },
    },
    res && arr ? points(ctrl, res, arr) : undefined,
  );
}

function pager(): VNode {
  const button = (cls: string, icon: string, title: string, go: () => void) =>
    h(`button.fbt.is.${cls}`, {
      attrs: { 'data-icon': icon, title },
      hook: bind('click', go),
    });
  return h(
    'div.tour__controls',
    h('div.pager', [
      button('first', icons.first, i18n('study:first'), () => scroll?.end(-1)),
      button('prev', icons.prev, i18n('study:previous'), () => scroll?.page(-1)),
      h('span.page'),
      button('next', icons.next, i18n('study:next'), () => scroll?.page(1)),
      button('last', icons.last, i18n('study:last'), () => scroll?.end(1)),
    ]),
  );
}

function thead(ctrl: TournamentController, players: ArrangementPlayer[]): VNode {
  return h(
    'thead',
    h('tr', [
      h('th.rank', '#'),
      h('th.player', i18n('player')),
      h('th.points', { attrs: { title: i18n('points') } }, 'Σ'),
      ...players.map((player, i) =>
        h(
          'th.opponent',
          { attrs: { title: player.name }, class: { me: ctrl.opts.userId === player.id } },
          i + 1,
        ),
      ),
      h('th.filler'),
    ]),
  );
}

function tbody(ctrl: TournamentController, players: ArrangementPlayer[]): VNode {
  const maxScore = Math.max(0, ...players.filter(p => !p.kicked).map(p => p.score || 0));
  const arrangements = new Map(ctrl.data.standing.arrangements.map(a => [a.id, a]));

  return h(
    'tbody',
    { hook: bind('click', tableClick(ctrl)) },
    players.map((player, i) =>
      h('tr', { class: { kicked: !!player.kicked, me: ctrl.opts.userId === player.id } }, [
        rankCell(player, i + 1),
        h('td.player', renderPlayer(player, { asLink: true })),
        h(
          'td.points',
          { class: { winner: !player.kicked && !!maxScore && maxScore === player.score } },
          player.kicked ? '-' : player.score || 0,
        ),
        ...players.map(opponent => gameCell(ctrl, player, opponent, arrangements)),
        h('td.filler'),
      ]),
    ),
  );
}

function emptyState(ctrl: TournamentController, size: number): MaybeVNode {
  if (size === 0) return h('div.r-table__empty', i18n('noPlayersJoinedYet'));
  if (size === 1 && !ctrl.data.isFinished)
    return h('div.r-table__empty', i18n('waitingForOpponent'));
  return;
}

export function robinTable(ctrl: TournamentController): VNode {
  const players = ctrl.data.standing.players as ArrangementPlayer[];

  return h(
    'div.r-table',
    {
      attrs: { style: `--r-cols: ${players.length}` },
      hook: {
        insert: vnode => {
          const el = vnode.elm as HTMLElement;
          scroll?.destroy();
          scroll = robinScroll(el);
          columnHover(el);
        },
        // players joining or leaving change the width without a scroll or resize
        postpatch: () => scroll?.update(),
        destroy: () => {
          scroll?.destroy();
          scroll = undefined;
        },
      },
    },
    [
      h('div.r-table__top', [pager(), h('div.r-table__head', h('table', thead(ctrl, players)))]),
      h(
        'div.r-table__body',
        { attrs: { tabindex: 0, role: 'region', 'aria-label': i18n('standing') } },
        h('table', tbody(ctrl, players)),
      ),
      emptyState(ctrl, players.length),
    ],
  );
}
