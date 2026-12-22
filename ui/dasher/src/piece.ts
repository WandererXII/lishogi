import { assetUrl, loadCss } from 'common/assets';
import { i18n } from 'i18n';
import { i18nVariant } from 'i18n/variant';
import { h, type VNode } from 'snabbdom';
import { bind, type Close, header, isProMode, savePref } from './util';

type PieceSetKey = string;
type PieceSet = {
  key: PieceSetKey;
  name: string;
  pro?: boolean;
};
type Tab = 'standard' | 'chushogi' | 'kyotoshogi';

export interface PieceSetData {
  current: PieceSetKey;
  list: PieceSet[];
}

export interface PieceCtrl {
  std: PieceSetData;
  chu: PieceSetData;
  kyo: PieceSetData;
  activeTab: Tab;
  revealed: Record<Tab, number>;
  reveal(list: Element): void;
  setActiveTab(s: Tab): void;
  set(t: PieceSetKey): void;
  close: Close;
}

const revealBatch = 5;

export function ctrl(
  std: PieceSetData,
  chu: PieceSetData,
  kyo: PieceSetData,
  redraw: Redraw,
  close: Close,
): PieceCtrl {
  const isChushogi = !!document.body.querySelector('.main-v-chushogi');
  const isKyotoshogi = !isChushogi && !!document.body.querySelector('.main-v-kyotoshogi');
  const initialTab = isChushogi ? 'chushogi' : isKyotoshogi ? 'kyotoshogi' : 'standard';
  loadCssPieces(initialTab);
  return {
    std: std,
    chu: chu,
    kyo: kyo,
    activeTab: initialTab,
    revealed: { standard: 0, chushogi: 0, kyotoshogi: 0 },
    // Parsing every piece image at once blocks the menu from opening
    reveal(list: Element) {
      const tab = this.activeTab;
      const step = () => {
        if (!list.isConnected || this.revealed[tab] >= list.childElementCount) return;
        this.revealed[tab] += revealBatch;
        redraw();
        requestAnimationFrame(step);
      };
      requestAnimationFrame(step);
    },
    setActiveTab(s: Tab) {
      this.activeTab = s;
      loadCssPieces(this.activeTab);
      redraw();
      if (s !== 'standard') window.scrollTo(0, 0);
    },
    set(key: PieceSetKey) {
      if (this.activeTab === 'chushogi') chu.current = key;
      else if (this.activeTab === 'kyotoshogi') kyo.current = key;
      else std.current = key;

      applyPiece(key, this.activeTab);

      const prefix = variantPrefix(this.activeTab);
      const path = prefix ? `${prefix}PieceSet` : 'pieceSet';
      savePref(path, { set: key }).catch(() =>
        window.lishogi.announce({ msg: i18n('failedToSavePreference') }),
      );
      redraw();
    },
    close,
  };
}

export function view(ctrl: PieceCtrl): VNode {
  const revealed = ctrl.revealed[ctrl.activeTab];
  return h('div.sub.piece', [
    header(i18n('pieceSet'), () => ctrl.close()),
    h(
      'div.categ-tabs',
      {
        hook: bind('click', e => {
          const tab = ((e.target as HTMLElement).dataset.tab || 'standard') as Tab;
          ctrl.setActiveTab(tab);
        }),
      },
      (['standard', 'chushogi', 'kyotoshogi'] as const).map(v =>
        h(
          'button',
          { attrs: { 'data-tab': v }, class: { active: ctrl.activeTab === v } },
          i18nVariant(v),
        ),
      ),
    ),
    h(
      'div.list-wrap',
      {
        hook: bind('click', e => {
          const pieceSet = (e.target as HTMLElement).dataset.value;
          if (pieceSet) ctrl.set(pieceSet);
        }),
      },
      h(
        `div.list.tab-${ctrl.activeTab}`,
        {
          key: ctrl.activeTab,
          hook: { insert: vnode => ctrl.reveal(vnode.elm as Element) },
        },
        ctrl.activeTab === 'chushogi'
          ? ctrl.chu.list.map(pieceView(ctrl.chu.current, revealed))
          : ctrl.activeTab === 'kyotoshogi'
            ? ctrl.kyo.list.map(pieceView(ctrl.kyo.current, revealed))
            : ctrl.std.list.map(pieceView(ctrl.std.current, revealed)),
      ),
    ),
  ]);
}

function pieceView(current: PieceSetKey, revealed: number) {
  return (p: PieceSet, i: number) =>
    h(
      'button.no-square',
      {
        attrs: { title: p.name, 'data-value': p.key, disabled: !p.pro && isProMode() },
        class: { active: current === p.key, 'not-pro': !p.pro },
      },
      i < revealed ? h('piece') : undefined,
    );
}

function applyPiece(key: PieceSetKey, tab: Tab) {
  const prefix = variantPrefix(tab);
  const sprite = document.getElementById(`${prefix ? `${prefix}-` : ''}piece-sprite`);
  sprite?.setAttribute('href', sprite.getAttribute('href')!.replace(/\w+\.css/, `${key}.css`));

  if (tab === 'chushogi') document.body.dataset.chuPieceSet = key;
  else if (tab === 'kyotoshogi') document.body.dataset.kyoPieceSet = key;
  else document.body.dataset.pieceSet = key;
}

function loadCssPieces(tab: Tab): void {
  loadCss(assetUrl(`piece-css/${tab}/lishogi.dasher.css`));
}

function variantPrefix(tab: Tab): string {
  return tab === 'standard' ? '' : tab.slice(0, 3);
}
