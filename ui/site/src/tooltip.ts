import { autoUpdate, computePosition, flip, hide, offset, shift, size } from '@floating-ui/dom';
import { icons } from 'common/icons';
import { destroy as destroyMiniBoard } from 'common/mini-board';
import { isHoverable } from 'common/mobile';
import { spinnerHtml } from 'common/spinner';
import { pubsub } from './pubsub';
import { text } from './xhr';

type Render = (popup: HTMLElement) => void;
const hooks = new WeakMap<HTMLElement, Render>();

export function hookTooltip(el: HTMLElement, render: Render): void {
  hooks.set(el, render);
}

function userPreview(el: HTMLElement, url: string): string {
  const user = encodeURIComponent(url.slice(url.lastIndexOf('/') + 1));
  const action = (href: string, icon: string) =>
    `<a class="btn-rack__btn" href="${href}" data-icon="${icon}"></a>`;
  return `<div class="upt__info">
    <div class="upt__info__top">
      <span class="user-link offline">${el.innerHTML}</span>
    </div>
  </div>
  <div class="upt__actions btn-rack">
    ${action(`/@/${user}/tv`, icons.television)}
    ${action(`/inbox/new?user=${user}`, icons.talk)}
    ${action(`/?user=${user}#friend`, icons.challenge)}
    <a class="btn-rack__btn relation-button" disabled></a>
  </div>`;
}

interface Tooltip {
  anchor: HTMLElement;
  popup: HTMLElement;
  dispose: () => void;
}

// A lobby popup can itself contain a user link.
const open: Tooltip[] = [];

function closeFrom(index: number) {
  for (const tip of open.splice(index)) {
    tip.dispose();
    tip.popup.querySelectorAll<HTMLElement>('.mini-board').forEach(destroyMiniBoard);
    tip.popup.remove();
  }
}

function show(anchor: HTMLElement) {
  if (!anchor.isConnected || open.some(tip => tip.anchor === anchor)) return;
  const hook = hooks.get(anchor);
  const game = anchor.classList.contains('glpt');
  const url = (anchor.dataset.href || anchor.getAttribute('href'))?.split(/[?#]/)[0];
  if (!hook && !url) return;

  const popup = document.createElement('div');
  popup.id = hook ? 'hook' : game ? 'miniGame' : 'userTooltip';
  popup.className = 'floating-tooltip';
  popup.style.visibility = 'hidden';
  const parentIndex = open.findIndex(tip => tip.popup.contains(anchor));
  closeFrom(parentIndex + 1);
  document.body.append(popup);

  function close() {
    const index = open.findIndex(tip => tip.popup === popup);
    if (index >= 0) closeFrom(index);
  }

  // Position a nested card outside the whole lobby popup so its actions stay clickable.
  const reference = open[parentIndex]?.popup ?? anchor;
  const above = anchor.dataset.ptPos
    ? anchor.dataset.ptPos === 'n'
    : game || hook || parentIndex >= 0 || anchor.closest('.crosstable');
  const placement = above ? 'top' : 'bottom';
  const update = () => position(reference, popup, placement, close);

  if (hook) hook(popup);
  else if (url) {
    popup.innerHTML = game ? spinnerHtml : userPreview(anchor, url);
    text('GET', `${url}/mini`).then(html => {
      if (!popup.isConnected) return;
      const focused = popup.querySelector<HTMLElement>(':focus');
      // Let flip measure the loaded content without the placeholder's size limits.
      popup.style.maxHeight = '';
      popup.style.maxWidth = '';
      popup.innerHTML = html;
      pubsub.emit('content_loaded');
      update();
      if (focused) {
        const links = Array.from(popup.querySelectorAll<HTMLAnchorElement>('a[href]'));
        (
          links.find(link => link.dataset.icon === focused.dataset.icon) ??
          links[0] ??
          anchor
        ).focus();
      }
    }, close);
  }

  const dispose = autoUpdate(reference, popup, update);
  open.push({ anchor, popup, dispose });
}

async function position(
  reference: HTMLElement,
  popup: HTMLElement,
  placement: 'top' | 'bottom',
  close: () => void,
) {
  const padding = 8;
  const { x, y, middlewareData } = await computePosition(reference, popup, {
    strategy: 'fixed',
    placement,
    middleware: [
      offset(5),
      flip({ padding }),
      shift({ padding }),
      size({
        padding,
        apply({ availableHeight, availableWidth }) {
          popup.style.maxHeight = `${Math.max(0, availableHeight)}px`;
          popup.style.maxWidth = `${Math.max(0, availableWidth)}px`;
        },
      }),
      hide(),
    ],
  });
  if (!reference.isConnected || middlewareData.hide?.referenceHidden) return close();
  Object.assign(popup.style, { left: `${x}px`, top: `${y}px`, visibility: 'visible' });
}

export function initTooltips(): void {
  let pending: number;
  let closing: number;
  const selector = '.ulpt, .glpt, .hooks__chart .plot';
  function enter(e: MouseEvent | FocusEvent) {
    if (!(e.target instanceof Element) || !isHoverable()) return;
    const anchor = e.target.closest<HTMLElement>(selector);
    if (!anchor || (e.relatedTarget instanceof Node && anchor.contains(e.relatedTarget))) return;
    clearTimeout(pending);
    pending = setTimeout(() => show(anchor), hooks.has(anchor) ? 100 : 200);
  }

  function leave(e: MouseEvent | FocusEvent) {
    if (!(e.target instanceof Element)) return;
    const anchor = e.target.closest(selector);
    if (anchor && e.relatedTarget instanceof Node && anchor.contains(e.relatedTarget)) return;
    if (anchor) clearTimeout(pending);
    if (!open.length || (!anchor && !e.target.closest('.floating-tooltip'))) return;
    clearTimeout(closing);
    closing = setTimeout(
      () => {
        const active = (el: HTMLElement) => el.matches(':hover, :focus-within');
        let count = open.length;
        while (count && !active(open[count - 1].anchor) && !active(open[count - 1].popup)) count--;
        closeFrom(count);
      },
      open[0].popup.id === 'hook' ? 200 : 100,
    );
  }

  document.body.addEventListener('mouseover', enter);
  document.body.addEventListener('mouseout', leave);
  document.body.addEventListener('focusin', enter);
  document.body.addEventListener('focusout', leave);
  document.body.addEventListener('keydown', e => {
    const tip = open[open.length - 1];
    if (e.key === 'Escape') {
      if (tip && (tip.anchor === e.target || tip.popup.contains(document.activeElement))) {
        e.stopPropagation();
        tip.anchor.focus();
      }
      clearTimeout(pending);
      closeFrom(0);
    } else if (tip && e.key === 'Tab' && !e.defaultPrevented) {
      // The popup lives under body. Bridge the two ends of its tab order to the trigger.
      const { anchor, popup } = tip;
      const links = popup.querySelectorAll<HTMLAnchorElement>('a[href]');
      if (!links.length) return;
      if (e.target === anchor && !e.shiftKey) {
        e.preventDefault();
        links[0].focus();
      } else if (e.target === (e.shiftKey ? links[0] : links[links.length - 1])) {
        // Forward Tab continues from the trigger to the next page control.
        if (e.shiftKey) e.preventDefault();
        anchor.focus();
      }
    }
  });
}
