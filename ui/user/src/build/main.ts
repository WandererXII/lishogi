import * as domData from 'common/data';
import { bindDropdownMenu } from 'common/dropdown-menu';
import { i18n } from 'i18n';

window.lishogi.ready.then(() => {
  $('.dropdown-menu-open').each(function (this: HTMLElement) {
    const panel = this.nextElementSibling;
    if (panel instanceof HTMLElement && panel.matches('.dropdown-menu'))
      bindDropdownMenu(this, panel, { closeOnSelect: true });
  });

  $('.user-show .note-zone-toggle').each(function (this: HTMLElement) {
    $(this).on('click', () => {
      const $zone = $('.user-show .note-zone').toggle();
      this.setAttribute('aria-expanded', String($zone.is(':visible')));
    });
    if (location.search.includes('note')) $(this).trigger('click');
  });

  $('.user-show .angles').each(function () {
    const $angles = $(this);
    const $content = $('.angle-content');
    const activeLinks = () => $('.user-show').find('.angles .active, #games .active');
    const select = ($links: JQuery) => {
      activeLinks().removeClass('active');
      $links.addClass('active');
    };
    // search replaces the header too, it can only be entered and left with a full page load
    const isSearch = () => $('#games .to-search').hasClass('active');

    let $loadedLinks = activeLinks(); // match the visible content
    let lastRequest = 0;

    function browseTo(path: string, $links: JQuery) {
      const request = ++lastRequest;
      select($links);

      window.lishogi.xhr.text('GET', path).then(
        html => {
          if (request !== lastRequest) return;

          const node = document.querySelector('.angle-content .infinitescroll');
          if (node) domData.get<any>(node, 'infinite-scroll')?.destroy();

          $content.html(html);
          $loadedLinks = activeLinks();
          window.lishogi.pubsub.emit('content_loaded');
          history.replaceState({}, '', path);
          window.lishogi.loadInfiniteScroll('.angle-content .infinitescroll');
        },
        () => {
          if (request !== lastRequest) return;

          select($loadedLinks);
          window.lishogi.announce({ msg: i18n('failedToLoadPage') });
        },
      );
    }
    $angles.on('click', 'a', function (this: HTMLAnchorElement) {
      if (isSearch()) return true;
      browseTo(this.href, $loadedLinks.filter('#games a').add(this));
      return false;
    });
    $('.user-show').on('click', '#games a', function (this: HTMLAnchorElement) {
      if (isSearch() || $(this).hasClass('to-search')) return true;
      browseTo(this.href, $angles.find('.to-games').add(this));
      return false;
    });
  });
});
