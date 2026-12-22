import * as domData from 'common/data';
import { delegate } from 'common/delegate';
import { bindDropdownMenu } from 'common/dropdown-menu';
import { i18n } from 'i18n';

window.lishogi.ready.then(() => {
  document.querySelectorAll<HTMLElement>('.dropdown-menu-open').forEach(trigger => {
    const panel = trigger.nextElementSibling;
    if (panel instanceof HTMLElement && panel.matches('.dropdown-menu'))
      bindDropdownMenu(trigger, panel, { closeOnSelect: true });
  });

  const noteToggle = document.querySelector<HTMLElement>('.user-show .note-zone-toggle');
  const noteZone = document.querySelector<HTMLElement>('.user-show .note-zone');
  if (noteToggle && noteZone) {
    noteToggle.addEventListener('click', () => {
      const show = !noteZone.getClientRects().length;
      noteZone.style.display = show ? 'block' : 'none';
      noteToggle.setAttribute('aria-expanded', String(show));
    });
    if (location.search.includes('note')) noteToggle.click();
  }

  const userShow = document.querySelector('.user-show');
  const angles = userShow?.querySelector('.angles');
  const content = document.querySelector('.angle-content');
  if (!userShow || !angles || !content) return;

  const activeLinks = () =>
    Array.from(userShow.querySelectorAll('.angles .active, #games .active'));
  const select = (links: Element[]) => {
    activeLinks().forEach(link => {
      link.classList.remove('active');
    });
    links.forEach(link => {
      link.classList.add('active');
    });
  };
  // search replaces the header too, it can only be entered and left with a full page load
  const isSearch = () => !!document.querySelector('#games .to-search.active');

  let loadedLinks = activeLinks(); // match the visible content
  let lastRequest = 0;

  function browseTo(path: string, links: Element[]) {
    const request = ++lastRequest;
    select(links);

    window.lishogi.xhr.text('GET', path).then(
      html => {
        if (request !== lastRequest) return;

        const node = document.querySelector('.angle-content .infinitescroll');
        if (node) domData.get<any>(node, 'infinite-scroll')?.destroy();

        content!.innerHTML = html;
        loadedLinks = activeLinks();
        window.lishogi.pubsub.emit('content_loaded');
        history.replaceState({}, '', path);
        window.lishogi.loadInfiniteScroll('.angle-content .infinitescroll');
      },
      () => {
        if (request !== lastRequest) return;

        select(loadedLinks);
        window.lishogi.announce({ msg: i18n('failedToLoadPage') });
      },
    );
  }
  delegate<HTMLAnchorElement>(angles, 'click', 'a', (link, e) => {
    if (isSearch()) return;
    e.preventDefault();
    browseTo(link.href, [...loadedLinks.filter(l => l.matches('#games a')), link]);
  });
  delegate<HTMLAnchorElement>(userShow, 'click', '#games a', (link, e) => {
    if (isSearch() || link.classList.contains('to-search')) return;
    e.preventDefault();
    browseTo(link.href, [...angles.querySelectorAll('.to-games'), link]);
  });
});
