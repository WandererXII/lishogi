import { loadPieceSpriteByVariant } from 'common/assets';
import * as data from 'common/data';
import type { Api } from 'shogiground/api';
import type { Config } from 'shogiground/config';
import { usiToSquareNames } from 'shogiops/compat';
import { handRoles } from 'shogiops/position/util';
import { forsythToRole } from 'shogiops/sfen';
import { resize } from '../util';

function parseSfen(el: HTMLElement): void {
  const lm = el.dataset.lastmove;
  const sfen = el.dataset.sfen;
  const hands = sfen && sfen.split(' ').length > 2 ? sfen.split(' ')[2] : '';
  const color = (el.dataset.color || 'sente') as Color;
  const variant = (el.dataset.variant || 'standard') as VariantKey;
  const config: Config = {
    coordinates: { enabled: false },
    orientation: color,
    drawable: { enabled: false, visible: false },
    viewOnly: true,
    sfen: { board: sfen, hands: hands },
    hands: { roles: handRoles(variant), inlined: variant !== 'chushogi' },
    lastDests: lm ? usiToSquareNames(lm) : undefined,
    forsyth: {
      fromForsyth: forsythToRole(variant),
    },
  };

  loadPieceSpriteByVariant(variant);

  const sg = data.get<Api>(el, 'shogiground');
  if (sg) sg.set(config);
  else {
    const sgWrap = document.createElement('div');
    sgWrap.classList.add('sg-wrap');
    el.appendChild(sgWrap);
    data.set(el, 'shogiground', window.Shogiground(config, { board: sgWrap }));
    document.querySelectorAll('.sg-wrap.preload').forEach(el => {
      el.remove();
    });
  }
}

window.lishogi.ready.then(() => {
  const featuredEl = document.getElementById('featured-game')!;
  const board = (): HTMLAnchorElement => {
    return featuredEl.querySelector<HTMLAnchorElement>('a.mini-board')!;
  };
  parseSfen(board());

  if (!window.EventSource) return;

  const source = new EventSource(document.body.dataset.streamUrl!);
  source.addEventListener(
    'message',
    e => {
      const msg = JSON.parse(e.data);
      if (msg.t === 'featured') {
        data.get<Api>(board(), 'shogiground')?.destroy();
        featuredEl.innerHTML = msg.d.html;
        featuredEl.querySelectorAll('a').forEach(anchor => {
          anchor.setAttribute('target', '_blank');
        });
        parseSfen(board());
        resize(featuredEl);
      } else if (msg.t == 'sfen') {
        const boardEl = board();
        boardEl.dataset.sfen = msg.d.sfen;
        boardEl.dataset.lastmove = msg.d.lm;
        parseSfen(boardEl);
      }
    },
    false,
  );

  resize(featuredEl);
  window.addEventListener('resize', () => resize(featuredEl));
});
