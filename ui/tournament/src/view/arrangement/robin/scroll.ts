// The header row sticks to the top of the page while the body scrolls with it, so they are two
// separate tables. This keeps their horizontal scroll in sync and drives the column pager.
export interface RobinScroll {
  update(): void;
  page(dir: -1 | 1): void;
  end(dir: -1 | 1): void;
  destroy(): void;
}

export function robinScroll(wrap: HTMLElement): RobinScroll {
  const head = wrap.querySelector<HTMLElement>('.r-table__head')!;
  const body = wrap.querySelector<HTMLElement>('.r-table__body')!;
  const pager = wrap.querySelector<HTMLElement>('.pager')!;
  const range = pager.querySelector<HTMLElement>('.page')!;
  const back = pager.querySelectorAll<HTMLButtonElement>('.first, .prev');
  const forward = pager.querySelectorAll<HTMLButtonElement>('.next, .last');

  // columns between the fixed left part and the right edge
  const columns = () => {
    const ths = head.querySelectorAll<HTMLElement>('th.opponent');
    const total = ths.length;
    const width = ths[0]?.offsetWidth || 1;
    const fixed = ths[0]?.offsetLeft || 0;
    const visible = Math.min(total, Math.max(1, Math.floor((body.clientWidth - fixed) / width)));
    const maxScroll = body.scrollWidth - body.clientWidth;
    const atEnd = body.scrollLeft >= maxScroll - 1;
    const first = atEnd ? total - visible : Math.round(body.scrollLeft / width);
    return { total, width, visible, maxScroll, atEnd, first };
  };

  const update = () => {
    const c = columns();
    wrap.classList.toggle('scrollable', c.maxScroll > 1);
    range.textContent = `${c.first + 1}-${Math.min(c.total, c.first + c.visible)} / ${c.total}`;
    back.forEach(b => {
      b.disabled = body.scrollLeft <= 0;
    });
    forward.forEach(b => {
      b.disabled = c.atEnd;
    });
  };

  // the head only leads when swiped itself, echoing our own change would stop a smooth scroll
  let synced = 0;
  body.addEventListener(
    'scroll',
    () => {
      head.scrollLeft = body.scrollLeft;
      synced = head.scrollLeft;
      update();
    },
    { passive: true },
  );
  head.addEventListener(
    'scroll',
    () => {
      if (Math.abs(head.scrollLeft - synced) >= 1) body.scrollLeft = head.scrollLeft;
    },
    { passive: true },
  );

  const observer = new ResizeObserver(update);
  observer.observe(body);
  update();

  return {
    update,
    page(dir) {
      const c = columns();
      body.scrollTo({ left: (c.first + dir * c.visible) * c.width, behavior: 'smooth' });
    },
    end: dir => body.scrollTo({ left: dir < 0 ? 0 : body.scrollWidth, behavior: 'smooth' }),
    destroy: () => observer.disconnect(),
  };
}
