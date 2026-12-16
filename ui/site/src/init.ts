import { assetUrl, lishogiScriptPath, loadCssPath, loadLishogiScript } from 'common/assets';
import * as domData from 'common/data';
import { icons } from 'common/icons';
import { initAll as initMiniBoards, update as updateMiniBoard } from 'common/mini-board';
import { wsConnect, wsConnected } from 'common/ws';
import { i18n } from 'i18n';
import { announce } from './announce';
import { challengeApp } from './challenge';
import { initFollowingApp } from './following';
import { loadInfiniteScroll } from './infinite-scroll';
import { fillJquery } from './jquery';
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
  fillJquery();
  pubsub.on('socket.in.crowd', updateWatchers);

  requestAnimationFrame(() => {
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
          });
          if (el.classList.contains('flatpickr--disabled')) fp._input.disabled = true;
        });
      }
    }
    setTimeout(renderFlatpickr, 200);
    pubsub.on('content_loaded', renderFlatpickr);
  });

  setTimeout(() => {
    announce($('body').data('announce')); // server announcment
    pubsub.on('socket.in.announce', announce);

    $('#main-wrap').on('pointerdown', '.autoselect', function (e) {
      if (this === document.activeElement) return;
      e.preventDefault();
      this.focus();
      $(this).trigger('select');
    });
    $('#main-wrap').on('click', 'button.copy', function (this: HTMLElement) {
      $(`#${$(this).data('rel')}`).trigger('select');
      const targetId = $(this).data('rel');
      const textToCopy = $(`#${targetId}`).val() as string;
      navigator.clipboard
        .writeText(textToCopy)
        .then(() => {
          this.classList.add('copied');

          const prevTimeout = domData.get<number>(this, 'copyTimeout');
          if (prevTimeout) clearTimeout(prevTimeout);

          domData.set(
            this,
            'copyTimeout',
            setTimeout(() => {
              this.classList.remove('copied');
              domData.set(this, 'copyTimeout', undefined);
            }, 2000),
          );
        })
        .catch(err => {
          console.error('Failed to copy text: ', err);
        });
    });

    $(document).on('click', 'a.relation-button', function (this: HTMLAnchorElement) {
      const $a = $(this).addClass('processing').css('opacity', 0.3);
      const post = window.lishogi.xhr.text('POST', this.href);
      if ($a.closest('.upt__actions').length) {
        post.then(html => {
          $a.replaceWith(html);
        });
      } else {
        post.then(() => {
          reload();
        });
      }
      return false;
    });

    $('.mselect .button').on('click', function (this: HTMLElement) {
      const $p = $(this).parent();
      $p.toggleClass('shown');
      setTimeout(() => {
        const handler = (e: JQuery.ClickEvent) => {
          if ($.contains($p[0], e.target)) return;
          $p.removeClass('shown');
          $('html').off('click', handler);
        };
        $('html').on('click', handler);
      }, 10);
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

    // dasher
    {
      let booted = false;

      $('#top .dasher').on('keydown', function (this: HTMLElement, e) {
        if (
          e.key !== 'Escape' ||
          !this.classList.contains('shown') ||
          $('.sp-container:not(.sp-hidden)').length
        )
          return;
        e.stopPropagation();
        const toggle = this.querySelector<HTMLButtonElement>('.toggle')!;
        toggle.focus();
        toggle.click();
      });

      const boot = () => {
        if (booted) return;
        booted = true;
        const $dasher = $('#dasher_app');
        if ($dasher.is(':empty') || $dasher.find('.retry').length) $dasher.html(initiatingHtml);
        loadCssPath('dasher');
        loadLishogiScript('dasher')
          .then(() => window.lishogi.modules.dasher!())
          .catch(() => {
            booted = false;
            $dasher.empty().append(
              $('<button class="retry">')
                .text(`${i18n('error.unknown')} — ${i18n('retry')}`)
                .on('click', e => {
                  e.stopPropagation();
                  boot();
                }),
            );
          });
      };
      $('#top .dasher .toggle').on('mouseover click', boot);
    }

    // cli
    {
      const $wrap = $('#clinput');
      if (!$wrap.length) return;
      let booted = false;
      const $input = $wrap.find('input');
      const boot = () => {
        if (booted) return;
        booted = true;
        loadLishogiScript('misc.cli').then(() =>
          window.lishogi.modules.miscCli!({ $wrap, toggle }),
        );
      };
      const toggle = () => {
        boot();
        $('body').toggleClass('clinput');
        if ($('body').hasClass('clinput')) $input.trigger('focus');
      };
      $wrap.find('a').on('mouseover click', e => (e.type === 'mouseover' ? boot : toggle)());
      mousetrap.bind('/', () => {
        $input.val('/');
        requestAnimationFrame(() => toggle());
        return false;
      });
      mousetrap.bind('s', () => requestAnimationFrame(() => toggle()));
      if ($('body').hasClass('blind-mode')) $input.one('focus', () => toggle());
    }

    for (const input of document.querySelectorAll<HTMLInputElement>('.user-autocomplete')) {
      const init = () =>
        userAutocomplete(input, {
          focus: input.autofocus,
          friend: $(input).data('friend'),
          tag: input.dataset.tag === 'span' ? 'span' : 'a',
        });
      if (input.autofocus || input === document.activeElement) init();
      else input.addEventListener('focus', init, { once: true });
    }

    $('#tn-tg').on('change', e => {
      const el = e.target as HTMLInputElement;
      document.body.classList.toggle('masked', el.checked);
    });

    loadInfiniteScroll('.infinitescroll');

    $('#top').on('click', 'a.toggle, .dasher > button.toggle', function (this: HTMLElement) {
      const $p = $(this).parent();
      $p.toggleClass('shown');
      $p.siblings('.shown')
        .removeClass('shown')
        .children('.toggle[aria-expanded]')
        .attr('aria-expanded', 'false');
      if (this.hasAttribute('aria-expanded'))
        this.setAttribute('aria-expanded', String($p.hasClass('shown')));
      const id = $p.hasClass('dasher') ? 'user_tag' : $(this).attr('id');
      window.lishogi.pubsub.emit(`top.toggle.${id}`);
      setTimeout(() => {
        const handler: (e: JQuery.ClickEvent) => void = (e: JQuery.ClickEvent) => {
          if (
            $.contains($p[0], e.target as HTMLElement) ||
            $('.sp-container:not(.sp-hidden)').length
          )
            return;
          $p.removeClass('shown').children('.toggle[aria-expanded]').attr('aria-expanded', 'false');
          $('html').off('click', handler);
        };
        $('html').on('click', handler);
      }, 10);
      return false;
    });
    $('a.delete, input.delete').on('click', () => confirm(i18n('delete')));
    $('body').on('click', 'input.confirm, button.confirm', function (this: HTMLElement) {
      return confirm($(this).attr('title') || i18n('confirm'));
    });

    $('#main-wrap').on('click', 'a.bookmark', function (this: HTMLAnchorElement) {
      const t = $(this).toggleClass('bookmarked');
      window.lishogi.xhr.text('POST', this.href);
      const count = (Number.parseInt(t.text(), 10) || 0) + (t.hasClass('bookmarked') ? 1 : -1);
      t.find('span').html(count > 0 ? count.toString() : '');
      return false;
    });

    mousetrap.bind('esc', () => {
      const $oc = $('#modal-wrap .close');
      if ($oc.length) $oc.trigger('click');
      else {
        const $input = $(':focus');
        if ($input.length) $input.trigger('blur');
      }
      return false;
    });

    if (!storage.get('grid'))
      setTimeout(() => {
        if (getComputedStyle(document.body).getPropertyValue('--grid')) storage.set('grid', '1');
        else
          window.lishogi.xhr
            .text('GET', assetUrl('oops/browser.html'))
            .then(html => $('body').prepend(html));
      }, 3000);

    // prevent zoom when keyboard shows on iOS
    if (/iPad|iPhone|iPod/.test(navigator.userAgent) && !(window as any).MSStream) {
      const el = document.querySelector('meta[name=viewport]')!;
      el.setAttribute('content', `${el.getAttribute('content')},maximum-scale=1.0`);
    }

    if (location.hash === '#blind' && !$('body').hasClass('blind-mode'))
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
    if ($('#announce').length || $('body').data('tournament-id') == data.id) return;
    const url = `/tournament/${data.id}`;
    $('body')
      .append(
        `<div id="announce">
          <a data-icon="${icons.trophy}" class="text" href="${url}">
            ${data.name}
          </a>
          <div class="actions">
            <a class="withdraw text" href="${url}/withdraw" data-icon="${icons.pause}">
              Pause
            </a>
            <a class="text" href="${url}" data-icon="${icons.play}">
              Resume
            </a>
          </div>
        </div>`,
      )
      .find('#announce .withdraw')
      .on('click', function (this: HTMLAnchorElement) {
        window.lishogi.xhr.text('POST', this.href);
        $('#announce').remove();
        return false;
      });
  });

  pubsub.on('socket.in.new_notification', (e: any) => {
    $('#notify-toggle').attr('data-count', e.unread || 0);
    window.lishogi.sound.playOnce('new-pm');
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
