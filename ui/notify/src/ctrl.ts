import notify from 'common/notification';
import { i18n } from 'i18n';
import type { Ctrl, NotifyData, NotifyOpts } from './interfaces';
import { asText } from './view';

const li = window.lishogi;

export default function ctrl(opts: NotifyOpts, redraw: Redraw): Ctrl {
  let data: NotifyData | undefined;
  let initiating = true;
  let scrolling = false;
  let recountedFor: string | undefined;
  // responses to older requests, or from before a live update or clear, are dropped
  let requestId = 0;
  let loadingPage: number | undefined;

  const readAllStorage = li.storage.make('notify-read-all');

  // alerts newer than what the other tab acknowledged stay unread
  readAllStorage.listen(e => {
    if (!data) return;
    const until = Number(e.value);
    if (data.pager.currentPage !== 1) {
      loadPage(data.pager.currentPage);
      return;
    }
    data.pager.currentPageResults.forEach(n => {
      if (n.date <= until) n.read = true;
    });
    data.unread = data.pager.currentPageResults.filter(n => !n.read).length;
    opts.setCount(data.unread);
    redraw();
  });

  // a dropdown left open in a background tab is not seen
  function acknowledge(): boolean {
    if (data?.pager.currentPage !== 1 || !data.unread) return false;
    if (document.visibilityState === 'hidden' || !opts.isVisible()) return false;
    const until = Math.max(0, ...data.pager.currentPageResults.map(n => n.date));
    opts.setNotified(until);
    data.unread = 0;
    readAllStorage.fire(`${until}`);
    return true;
  }

  document.addEventListener('visibilitychange', () => {
    if (acknowledge()) {
      opts.setCount(0);
      redraw();
    }
  });

  function update(d: NotifyData, incoming: boolean) {
    data = d;
    if (incoming) {
      recountedFor = undefined;
      requestId++;
      loadingPage = undefined;
    }
    acknowledge();
    initiating = false;
    scrolling = false;
    opts.setCount(data.unread);
    if (incoming) notifyNew();
    redraw();
  }

  function notifyNew() {
    if (data?.pager.currentPage !== 1) return;
    const notif = data.pager.currentPageResults.find(n => !n.read);
    if (!notif) return;
    if (!li.quietMode) li.sound.playOnce('new-pm');
    const text = asText(notif);
    // only these also reach the user as a web push (gameEnd: correspondence games)
    const pushed =
      ['privateMessage', 'corresAlarm', 'gameEnd'].includes(notif.type) &&
      Number.parseInt(li.storage.get('push-subscribed2') || '0', 10) + 86400000 >= Date.now(); // 24h
    if (!pushed && text)
      notify(text, notif.type === 'privateMessage' ? `pm-${notif.content.user.id}` : undefined);
  }

  function loadPage(page: number) {
    const id = ++requestId;
    loadingPage = page || 1;
    return window.lishogi.xhr.json('GET', '/notify', { url: { page: loadingPage } }).then(
      (d: any) => {
        if (id !== requestId) return;
        loadingPage = undefined;
        update(d, false);
      },
      () => {
        if (id !== requestId) return;
        loadingPage = undefined;
        initiating = false;
        scrolling = false;
        redraw();
        window.lishogi.announce({ msg: i18n('failedToLoadNotifications') });
      },
    );
  }

  function nextPage() {
    if (!data?.pager.nextPage) return;
    scrolling = true;
    loadPage(data.pager.nextPage);
    redraw();
  }

  function previousPage() {
    if (!data?.pager.previousPage) return;
    scrolling = true;
    loadPage(data.pager.previousPage);
    redraw();
  }

  function setVisible() {
    if (loadingPage === 1) return;
    if (
      !data ||
      (data.pager.currentPage === 1 &&
        (!opts.initiated || Date.now() - opts.initiated > 2000 || data.unread))
    )
      loadPage(1);
  }

  function setMsgRead(user: string) {
    if (!data) return;
    const results = data.pager.currentPageResults;
    const found = results.filter(
      n => n.type == 'privateMessage' && n.content.user.id == user && !n.read,
    );
    found.forEach(n => {
      n.read = true;
      data!.unread = Math.max(0, data!.unread - 1);
      opts.setCount(data!.unread);
    });
    // the sender's preview may be unread outside the cached page: let the server recount
    if (
      !found.length &&
      recountedFor !== user &&
      data.unread > results.filter(n => !n.read).length
    ) {
      recountedFor = user;
      loadPage(data.pager.currentPage);
    }
  }

  const emptyNotifyData = {
    pager: {
      currentPage: 1,
      maxPerPage: 1,
      currentPageResults: [],
      nbResults: 0,
      nbPages: 1,
    },
    unread: 0,
  };

  function clear() {
    window.lishogi.xhr.text('POST', '/notify/clear').then(
      _ => {
        requestId++;
        loadingPage = undefined;
        update(emptyNotifyData, false);
      },
      _ => window.lishogi.announce({ msg: i18n('failedToClearNotifications') }),
    );
  }

  return {
    redraw,
    data: () => data,
    initiating: () => initiating,
    scrolling: () => scrolling,
    update,
    nextPage,
    previousPage,
    loadPage,
    setVisible,
    setMsgRead,
    clear,
  };
}
