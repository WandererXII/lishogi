import { assetUrl, lishogiScriptPath, loadCssPath, loadLishogiScript } from 'common/assets';
import * as domData from 'common/data';
import { delegate } from 'common/delegate';
import { icons } from 'common/icons';
import { initAll as initMiniBoards, update as updateMiniBoard } from 'common/mini-board';
import { wsConnect, wsConnected } from 'common/ws';
import { i18n } from 'i18n';
import { announce } from './announce';
import { challengeApp } from './challenge';
import { initFollowingApp } from './following';
import { loadInfiniteScroll } from './infinite-scroll';
import { mousetrap } from './mousetrap';
import { redirect, reload } from './navigation';
import { notifyApp } from './notify';
import { pubsub } from './pubsub';
import { storage } from './storage';
import * as timeago from './timeago';
import { initTooltips } from './tooltip';
import { userAutocomplete } from './user-autocomplete';
import { initiatingHtml } from './util';
import { updateWatchers } from './watchers';

export function init(): void {
  pubsub.on('socket.in.crowd', updateWatchers);

  requestAnimationFrame(() => {
    const activeTab = document.querySelector<HTMLElement>('.subnav .active');
    const subnav = activeTab?.closest<HTMLElement>('.subnav');
    if (activeTab && subnav && subnav.scrollWidth > subnav.clientWidth)
      subnav.scrollLeft +=
        activeTab.getBoundingClientRect().left -
        subnav.getBoundingClientRect().left -
        (subnav.clientWidth - activeTab.offsetWidth) / 2;

    initMiniBoards();
    pubsub.on('content_loaded', initMiniBoards);
    pubsub.on('socket.in.sfen', (e: { id: string; sfen: Sfen; lm: Usi }) => {
      const els = document.querySelectorAll<HTMLElement>(`.mini-board-${e.id}`);
      if (els.length) {
        els.forEach(el => {
          el.dataset.sfen = e.sfen;
          updateMiniBoard(el, e.sfen, e.lm);
        });
      }
    });

    function renderTimeago() {
      requestAnimationFrame(() =>
        timeago.render([].slice.call(document.getElementsByClassName('timeago'), 0, 99)),
      );
    }
    function setTimeago(interval: number) {
      renderTimeago();
      setTimeout(() => setTimeago(interval * 1.1), interval);
    }
    setTimeago(1000);
    pubsub.on('content_loaded', renderTimeago);

    pubsub.on('content_loaded', () => {
      document.querySelectorAll('.flash').forEach(el => {
        el.addEventListener('click', () => el.classList.add('none'), { once: true });
      });
    });

    function renderFlatpickr() {
      if (window.flatpickr) {
        document.querySelectorAll('.flatpickr--init').forEach(el => {
          const fp = window.flatpickr(el, {
            enableTime: !el.classList.contains('flatpickr--no-time'),
            time_24hr: true,
            locale: document.documentElement.lang as any,
          });
          if (el.classList.contains('flatpickr--disabled')) fp._input.disabled = true;
        });
      }
    }
    setTimeout(renderFlatpickr, 200);
    pubsub.on('content_loaded', renderFlatpickr);
  });

  setTimeout(() => {
    const { announce: serverAnnouncement } = document.body.dataset;
    if (serverAnnouncement) announce(JSON.parse(serverAnnouncement));
    pubsub.on('socket.in.announce', announce);

    const mainWrap = document.getElementById('main-wrap');
    delegate<HTMLInputElement | HTMLTextAreaElement>(
      mainWrap,
      'pointerdown',
      '.autoselect',
      (input, e) => {
        if (input === document.activeElement) return;
        e.preventDefault();
        input.focus();
        input.select();
      },
    );
    delegate(mainWrap, 'click', 'button.copy', button => {
      const target = document.getElementById(button.dataset.rel!) as HTMLInputElement;
      target.select();
      navigator.clipboard
        .writeText(target.value)
        .then(() => {
          button.classList.add('copied');

          const prevTimeout = domData.get<number>(button, 'copyTimeout');
          if (prevTimeout) clearTimeout(prevTimeout);

          domData.set(
            button,
            'copyTimeout',
            setTimeout(() => {
              button.classList.remove('copied');
              domData.set(button, 'copyTimeout', undefined);
            }, 2000),
          );
        })
        .catch(err => {
          console.error('Failed to copy text: ', err);
        });
    });

    delegate<HTMLAnchorElement>(document, 'click', 'a.relation-button', (link, e) => {
      e.preventDefault();
      link.classList.add('processing');
      link.style.opacity = '0.3';
      const post = window.lishogi.xhr.text('POST', link.href);
      if (link.closest('.upt__actions')) {
        post.then(html => {
          link.outerHTML = html;
        });
      } else {
        post.then(() => {
          reload();
        });
      }
    });

    initTooltips();

    window.addEventListener('resize', () =>
      document.body.dispatchEvent(new Event('shogiground.resize')),
    );

    window.lishogi.challengeApp = challengeApp();
    pubsub.on('socket.in.challenges', (d: any) => {
      window.lishogi.challengeApp?.update(d);
    });
    window.lishogi.notifyApp = notifyApp();
    pubsub.on('socket.in.notifications', (d: any) => {
      window.lishogi.notifyApp?.update(d, true);
    });

    initFollowingApp();

    const isColorPickerOpen = () => !!document.querySelector('.sp-container:not(.sp-hidden)');

    // dasher
    {
      let booted = false;

      const dasher = document.querySelector<HTMLElement>('#top .dasher');
      const toggle = dasher?.querySelector<HTMLElement>('.toggle');
      dasher?.addEventListener('keydown', e => {
        if (e.key !== 'Escape' || !dasher.classList.contains('shown') || isColorPickerOpen())
          return;
        e.stopPropagation();
        toggle?.focus();
        toggle?.click();
      });

      const boot = () => {
        if (booted) return;
        booted = true;
        const app = document.getElementById('dasher_app')!;
        if (app.matches(':empty') || app.querySelector('.retry')) app.innerHTML = initiatingHtml;
        loadCssPath('dasher');
        loadLishogiScript('dasher')
          .then(() => window.lishogi.modules.dasher!())
          .catch(() => {
            booted = false;
            const error = document.createElement('p');
            error.textContent = i18n('error.unknown');
            const retry = document.createElement('button');
            retry.className = 'button retry';
            retry.textContent = i18n('retry');
            retry.addEventListener('click', e => {
              e.stopPropagation();
              boot();
            });
            const failed = document.createElement('div');
            failed.className = 'initiating load-failed';
            failed.append(error, retry);
            app.replaceChildren(failed);
          });
      };
      for (const event of ['mouseover', 'click']) toggle?.addEventListener(event, boot);
    }

    // cli
    {
      const wrap = document.getElementById('clinput');
      if (!wrap) return;
      let booted = false;
      const input = wrap.querySelector('input')!;
      const boot = () => {
        if (booted) return;
        booted = true;
        loadLishogiScript('misc.cli').then(() =>
          window.lishogi.modules.miscCli!({ input, toggle }),
        );
      };
      const toggle = () => {
        boot();
        if (document.body.classList.toggle('clinput')) input.focus();
      };
      const link = wrap.querySelector('a');
      link?.addEventListener('mouseover', boot);
      link?.addEventListener('click', toggle);
      mousetrap.bind('/', () => {
        input.value = '/';
        requestAnimationFrame(() => toggle());
        return false;
      });
      mousetrap.bind('s', () => requestAnimationFrame(() => toggle()));
      if (document.body.classList.contains('blind-mode'))
        input.addEventListener('focus', toggle, { once: true });
    }

    for (const input of document.querySelectorAll<HTMLInputElement>('.user-autocomplete')) {
      const init = () =>
        userAutocomplete(input, {
          focus: input.autofocus,
          tag: input.dataset.tag === 'span' ? 'span' : 'a',
        });
      if (input.autofocus || input === document.activeElement) init();
      else input.addEventListener('focus', init, { once: true });
    }

    document.getElementById('tn-tg')?.addEventListener('change', e => {
      const el = e.target as HTMLInputElement;
      document.body.classList.toggle('masked', el.checked);
    });

    loadInfiniteScroll('.infinitescroll');

    const closeTopMenu = (menu: Element) => {
      menu.classList.remove('shown');
      menu.querySelector(':scope > .toggle[aria-expanded]')?.setAttribute('aria-expanded', 'false');
    };
    const stop = (e: Event) => {
      e.preventDefault();
      e.stopPropagation();
    };
    delegate(document.getElementById('top'), 'click', 'a.toggle, button.toggle', (toggle, e) => {
      const { ctrlKey, metaKey, shiftKey } = e as MouseEvent;
      if (toggle.hasAttribute('href') && (ctrlKey || metaKey || shiftKey)) return;
      stop(e);
      const menu = toggle.parentElement!;
      const shown = menu.classList.toggle('shown');
      menu.parentElement!.querySelectorAll(':scope > .shown').forEach(el => {
        if (el !== menu) closeTopMenu(el);
      });
      if (toggle.hasAttribute('aria-expanded')) toggle.setAttribute('aria-expanded', `${shown}`);
      const id = menu.classList.contains('dasher') ? 'user_tag' : toggle.id;
      window.lishogi.pubsub.emit(`top.toggle.${id}`);
      setTimeout(() => {
        const handler = (e: MouseEvent) => {
          const target = e.target as Node;
          if ((target !== menu && menu.contains(target)) || isColorPickerOpen()) return;
          closeTopMenu(menu);
          document.documentElement.removeEventListener('click', handler);
        };
        document.documentElement.addEventListener('click', handler);
      }, 10);
    });
    document.querySelectorAll<HTMLElement>('a.delete, input.delete').forEach(el => {
      el.addEventListener('click', e => {
        if (!confirm(el.dataset.confirm || i18n('delete'))) stop(e);
      });
    });
    delegate(document.body, 'click', 'input.confirm, button.confirm', (button, e) => {
      if (!confirm(button.title || i18n('confirm'))) stop(e);
    });

    delegate<HTMLAnchorElement>(mainWrap, 'click', 'a.bookmark', (link, e) => {
      stop(e);
      const bookmarked = link.classList.toggle('bookmarked');
      window.lishogi.xhr.text('POST', link.href);
      const count = (Number.parseInt(link.textContent!, 10) || 0) + (bookmarked ? 1 : -1);
      link.querySelector('span')!.textContent = count > 0 ? `${count}` : '';
    });

    delegate<HTMLSelectElement>(mainWrap, 'change', '.mselect__select', select => {
      location.href = select.value;
    });
    // going back can restore the page with the picked option still selected
    window.addEventListener('pageshow', e => {
      if (!e.persisted) return;
      document.querySelectorAll<HTMLOptionElement>('.mselect__select option').forEach(option => {
        option.selected = option.defaultSelected;
      });
    });

    mousetrap.bind('esc', e => {
      // e.g. an open date picker, closes only itself
      if (e.defaultPrevented) return;
      const closeButtons = document.querySelectorAll<HTMLElement>('#modal-wrap .close');
      closeButtons.forEach(button => {
        button.click();
      });
      if (!closeButtons.length) (document.activeElement as HTMLElement | null)?.blur();
      return false;
    });

    if (!storage.get('grid'))
      setTimeout(() => {
        if (getComputedStyle(document.body).getPropertyValue('--grid')) storage.set('grid', '1');
        else
          window.lishogi.xhr
            .text('GET', assetUrl('oops/browser.html'))
            .then(html => document.body.insertAdjacentHTML('afterbegin', html));
      }, 3000);

    // prevent zoom when keyboard shows on iOS
    if (/iPad|iPhone|iPod/.test(navigator.userAgent) && !(window as any).MSStream) {
      const el = document.querySelector('meta[name=viewport]')!;
      el.setAttribute('content', `${el.getAttribute('content')},maximum-scale=1.0`);
    }

    if (location.hash === '#blind' && !document.body.classList.contains('blind-mode'))
      window.lishogi.xhr
        .text('POST', '/toggle-blind-mode', {
          formData: {
            enable: 1,
            redirect: '/',
          },
        })
        .then(reload);
  });

  pubsub.on('socket.in.redirect', d => {
    window.lishogi.properReload = true;
    redirect(d);
  });

  pubsub.on('socket.in.tournamentReminder', (data: any) => {
    if (document.getElementById('announce') || document.body.dataset.tournamentId === data.id)
      return;
    const url = `/tournament/${data.id}`;
    document.body.insertAdjacentHTML(
      'beforeend',
      `<div id="announce">
        <a data-icon="${icons.trophy}" class="text" href="${url}">
          ${data.name}
        </a>
        <div class="actions">
          <a class="withdraw text" href="${url}/withdraw" data-icon="${icons.pause}">
            ${i18n('pause')}
          </a>
          <a class="text" href="${url}" data-icon="${icons.play}">
            ${i18n('backToTournament')}
          </a>
        </div>
      </div>`,
    );
    const el = document.getElementById('announce')!;
    const withdraw = el.querySelector<HTMLAnchorElement>('.withdraw')!;
    withdraw.addEventListener('click', e => {
      e.preventDefault();
      window.lishogi.xhr.text('POST', withdraw.href);
      el.remove();
    });
  });

  if ('serviceWorker' in navigator && 'Notification' in window && 'PushManager' in window) {
    try {
      const workerUrl = new URL(
        assetUrl(lishogiScriptPath('service-worker'), {
          sameDomain: true,
        }),
        self.location.href,
      );
      workerUrl.searchParams.set('asset-url', document.body.getAttribute('data-asset-url')!);
      if (document.body.getAttribute('data-dev')) workerUrl.searchParams.set('dev', '1');
      const updateViaCache = document.body.getAttribute('data-dev') ? 'none' : 'all';
      navigator.serviceWorker.register(workerUrl.href, { scope: '/', updateViaCache }).then(reg => {
        const pushStorage = storage.make('push-subscribed2');
        const vapid = document.body.getAttribute('data-vapid');
        // The server keys subscriptions by session, so a page without a user means
        // the session is gone: forget the flag so the next login subscribes again.
        // Without a vapid key web push is off, so nothing will arrive either.
        if (!document.body.hasAttribute('data-user') || !vapid) pushStorage.remove();
        else if (vapid && Notification.permission == 'granted') {
          reg.pushManager.getSubscription().then(sub => {
            const curKey = sub?.options.applicationServerKey;
            const isNewKey =
              curKey && btoa(String.fromCharCode(...new Uint8Array(curKey))) !== vapid;
            const resub =
              isNewKey || Number.parseInt(pushStorage.get() || '0', 10) + 43200000 < Date.now(); // 12 hours
            if (!sub || resub) {
              const subscribeOptions = {
                userVisibleOnly: true,
                applicationServerKey: Uint8Array.from(atob(vapid), c => c.charCodeAt(0)),
              };
              (isNewKey
                ? sub.unsubscribe().then(() => reg.pushManager.subscribe(subscribeOptions))
                : reg.pushManager.subscribe(subscribeOptions)
              ).then(
                sub =>
                  fetch('/push/subscribe', {
                    method: 'POST',
                    headers: {
                      'Content-Type': 'application/json',
                    },
                    body: JSON.stringify(sub),
                  }).then(res => {
                    if (res.ok && !res.redirected) pushStorage.set(`${Date.now()}`);
                    else sub.unsubscribe();
                  }),
                err => {
                  console.log('push subscribe failed', err.message);
                  if (sub) sub.unsubscribe();
                },
              );
            }
          });
        } else {
          pushStorage.remove();
          reg.pushManager.getSubscription().then(sub => sub?.unsubscribe());
        }
      });
    } catch (err) {
      console.error(err);
    }
  }
}

export function initSocket(): void {
  if (!wsConnected()) wsConnect('/socket/v4', false);
}
