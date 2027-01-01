import { icons } from 'common/icons';
import { i18n, i18nPluralSame } from 'i18n';

const defaultMaxCategs = 3;

window.lishogi.ready.then(() => {
  const match = window.location.pathname.match(/^\/article\/([^/]+)\//);
  const id = match?.[1];
  if (!id) throw new Error('no id');

  const chipList = document.querySelector<HTMLElement>('.chip-list[data-url]');

  if (chipList) {
    const maxCategs = Number(chipList.dataset.max) || defaultMaxCategs;
    const chips = Array.from(chipList.querySelectorAll<HTMLElement>('.chip'));
    const keys = new Set(chips.map(chip => chip.dataset.categ!));
    let selected = new Set<string>(
      chips.filter(chip => chip.classList.contains('selected')).map(chip => chip.dataset.categ!),
    );
    let saved = new Set(selected);

    function updateChip(chip: HTMLElement) {
      const on = selected.has(chip.dataset.categ!);
      chip.classList.toggle('selected', on);
      chip.setAttribute('aria-pressed', String(on));
    }

    function updateFullState() {
      if (selected.size >= maxCategs) chipList!.classList.add('full');
      else chipList!.classList.remove('full');
    }
    updateFullState();

    function render() {
      chips.forEach(updateChip);
      updateFullState();
    }

    let timer: Timeout | undefined;
    let inflight = false;
    let dirty = false;

    // one request at a time; the server's list wins unless the user changed something meanwhile
    async function sync() {
      clearTimeout(timer);
      timer = undefined;
      if (inflight || !dirty) return;
      dirty = false;
      inflight = true;
      try {
        const res: string[] = await window.lishogi.xhr.json('POST', chipList!.dataset.url!, {
          url: {
            categs: [...selected].join(','),
          },
        });
        saved = new Set(res.filter(c => keys.has(c)));
      } catch (_) {
        if (!dirty)
          window.lishogi.announce({ tpe: 'failure', msg: i18n('failedToSaveCategories') });
      }
      inflight = false;
      if (dirty) {
        if (!timer) sync();
      } else {
        selected = new Set(saved);
        render();
      }
    }

    function update() {
      dirty = true;
      clearTimeout(timer);
      timer = setTimeout(sync, 1000);
    }

    window.addEventListener('beforeunload', e => {
      if (!dirty && !inflight) return;
      if (timer) sync();
      e.preventDefault();
    });

    chips.forEach(chip => {
      chip.addEventListener('click', () => {
        const c = chip.dataset.categ!;
        const on = selected.has(c);

        if (!on && selected.size >= maxCategs) {
          window.lishogi.announce({
            tpe: 'failure',
            msg: i18nPluralSame('article:maxCategoriesX', maxCategs),
          });
          return;
        }

        on ? selected.delete(c) : selected.add(c);
        updateChip(chip);

        updateFullState();
        update();
      });
    });
  }

  document.querySelectorAll<HTMLElement>('.like-button').forEach(btn => {
    btn.addEventListener('click', async () => {
      if (btn.closest('.no-likes')) return;

      const likedBefore = btn.dataset.liked === 'true';
      const likedAfter = !likedBefore;

      let res: string;
      try {
        res = await window.lishogi.xhr.text('POST', `/article/like/${id}`, {
          url: { v: String(likedAfter) },
        });
      } catch (_) {
        window.lishogi.announce({ tpe: 'failure', msg: i18n('article:failedToSaveLike') });
        return;
      }

      document.querySelectorAll<HTMLElement>('.like-button').forEach(b => {
        b.dataset.liked = String(likedAfter);
        b.textContent = res;
        b.dataset.icon = likedAfter ? icons.heartFull : icons.heartOutline;
      });
    });
  });
});
