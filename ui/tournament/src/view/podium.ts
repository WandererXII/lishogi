import { i18n } from 'i18n';
import { h, type VNode } from 'snabbdom';
import type { BasePlayer } from '../interfaces';
import { playerName, ratio2percent } from './util';

interface PodiumPlayer {
  player: BasePlayer;
  points: number;
  games: number;
  wins: number;
  // only some formats have more
  extra?: [string, string | number][];
}

function stats(p: PodiumPlayer): VNode {
  const rows: [string, string | number][] = [
    [i18n('points'), p.points],
    [i18n('gamesPlayed'), p.games],
  ];
  if (p.games) rows.push([i18n('winRate'), ratio2percent(p.wins / p.games)]);
  return h(
    'table.stats',
    [...rows, ...(p.extra || [])].map(([name, value]) => h('tr', [h('th', name), h('td', value)])),
  );
}

function position(p: PodiumPlayer | undefined, pos: string): VNode | undefined {
  if (!p) return;
  return h(`div.${pos}`, [
    h('div.trophy'),
    h('a.text.ulpt.user-link', { attrs: { href: `/@/${p.player.name}` } }, playerName(p.player)),
    stats(p),
  ]);
}

// the same in all formats, best player first
export function podium(players: PodiumPlayer[]): VNode {
  return h('div.tour__podium', [
    position(players[1], 'second'),
    position(players[0], 'first'),
    position(players[2], 'third'),
  ]);
}
