import { modalJs } from 'common/modal';
import { getPerfIcon } from 'common/perf-icons';
import { finished } from 'game/status';
import viewStatus from 'game/view/status';
import { i18n } from 'i18n';
import { type Rank, rankFromRating, rankName } from 'shogi/rank';
import { isHandicap } from 'shogiops/handicaps';
import type { RoundData } from '../interfaces';

export function hasGameOverModal(d: RoundData): boolean {
  return (
    !d.simul &&
    !d.player.spectator &&
    finished(d) &&
    (d.game.plies > 1 || d.player.ratingDiff !== undefined)
  );
}

export function gameOverModal(d: RoundData): void {
  const { status, winner, variant, initialSfen } = d.game;
  const result = !winner ? 'draw' : winner === d.player.color ? 'victory' : 'defeat';
  const handicap = isHandicap({ rules: variant.key, sfen: initialSfen });

  modalJs({
    class: 'game-over',
    animated: true,
    content: `
    <div class="game-over__banner ${result}">
      <h2>${i18n(result)}</h2>
      <p>${viewStatus(variant.key, status, winner, handicap)}</p>
    </div>
    ${ratingHtml(d)}`,
  });
}

function ratingHtml(d: RoundData): string {
  const { rating: before, ratingDiff: diff } = d.player;
  if (!before || diff === undefined) return '';

  const after = before + diff;
  const provisional = !!d.player.user?.perfs[d.game.perf]?.prov;
  const perfIcon = `data-icon="${getPerfIcon(d.game.perf as Perf)}"`;
  const diffHtml = `<div class="game-over__diff ${diff > 0 ? 'up' : diff < 0 ? 'down' : ''}">${
    diff > 0 ? `+${diff}` : diff < 0 ? `−${-diff}` : '±0'
  }</div>`;

  const noRanks = document.body.classList.contains('no-ranks');
  if (provisional || noRanks)
    return `
    <div class="game-over__rating">
      ${noRanks ? '' : `<div class="game-over__rank unranked">${emblem('?')}</div>`}
      <div class="game-over__number text" ${perfIcon}>${after}${provisional ? '?' : ''}</div>
      ${diffHtml}
      ${noRanks ? '' : `<p class="game-over__note">${i18n('ranksAfterStable')}</p>`}
    </div>`;

  const oldRank = rankFromRating(before);
  const rank = rankFromRating(after);
  const isFirst = !!d.player.provisional;
  const rankedUp = !isFirst && rank.min > oldRank.min;
  const isTop = rankFromRating(rank.max) === rank;

  const fill = isTop ? 100 : percent(rank, after);
  const title = isFirst ? i18n('rankGrade') : rankedUp ? i18n('youRankedUp') : '';

  return `
    <div class="game-over__rating">
      ${title ? `<div class="game-over__title">${title}</div>` : ''}
      <div class="game-over__rank r-${rank.enName}">
        ${emblem()}
        <strong>${rankName(rank)}</strong>
      </div>
      <div class="game-over__bar"><div style="width:${fill}%"></div></div>
      <div class="game-over__progress">
        <span class="text" ${perfIcon}>${i18n('rating')}</span>
        <span><strong>${after}</strong>${isTop ? '' : ` / ${rank.max}`}</span>
      </div>
      ${diffHtml}
    </div>`;
}

function percent(rank: Rank, rating: number): number {
  const p = (100 * (rating - rank.min)) / (rank.max - rank.min);
  return Math.round(Math.max(0, Math.min(100, p)));
}

const emblem = (text = '') => `
<svg viewBox="0 0 140 116" aria-hidden="true">
  <path class="plate" d="M70 2 108 20 120 112H20L32 20z"/>
  <path class="edge" d="M41 30 70 16 99 30M31 103H109"/>
  <path fill="currentColor" d="M70 25 93 35 101 84V95H39V84L47 35z"/>
  <path fill="#fff" opacity=".15" d="M70 25 101 84H39L47 35z"/>
  <path fill="#000" opacity=".6" d="M39 84H101V95H39z"/>
  <path fill="none" stroke="#fff" stroke-opacity=".55" d="M39.5 84 47.4 35.4 70 25.6 92.6 35.4"/>
  ${text && `<text x="70" y="74" text-anchor="middle">${text}</text>`}
</svg>`;
