import { loadCssPath } from 'common/assets';
import { prop, requestIdleCallbackWithFallback } from 'common/common';
import { i18nPluralSame } from 'i18n';
import type {
  ChatCtrl,
  ChatOpts,
  Line,
  ModerationCtrl,
  Permissions,
  Tab,
  ViewModel,
} from './interfaces';
import { moderationCtrl } from './moderation';
import { noteCtrl } from './note';
import { presetCtrl } from './preset';

const li = window.lishogi;

export default function (opts: ChatOpts, redraw: Redraw): ChatCtrl {
  const data = opts.data;
  data.domVersion = 1; // increment to force redraw
  const maxLines = 200;
  const maxLinesDrop = 50; // how many lines to drop at once
  data.maxLineLength = 140;

  const palantir = {
    instance: undefined,
    loaded: false,
    enabled: prop(!!data.palantir),
  };

  const allTabs: Tab[] = ['discussion'];
  if (opts.noteId) allTabs.push('note');
  if (opts.plugin) allTabs.push(opts.plugin.tab.key);

  const tabStorage = li.storage.make('chat.tab');
  const storedTab = tabStorage.get();

  const chatEnabledKey = 'nochat';

  let moderation: ModerationCtrl | undefined;

  const vm: ViewModel = {
    tab: allTabs.find(tab => tab === storedTab) || allTabs[0],
    enabled: opts.alwaysEnabled || !li.storage.get(chatEnabledKey),
    timeout: opts.timeout,
    writeable: opts.writeable,
  };

  /* If discussion is disabled, and we have another chat tab,
   * then select that tab over discussion */
  if (
    !opts.alwaysEnabled &&
    allTabs.length > 1 &&
    vm.tab === 'discussion' &&
    li.storage.get('nochat')
  )
    vm.tab = allTabs[1];

  // same conditions as the enabled chat input
  const canPost = (): boolean =>
    vm.writeable && !vm.timeout && !(data.loginRequired && !data.userId) && !data.restricted;

  const post = (text: string): boolean => {
    text = text.trim();
    if (!text || !canPost()) return false;
    if (text.length > data.maxLineLength) {
      alert(i18nPluralSame('maximumNbCharacters', data.maxLineLength));
      return false;
    }
    li.pubsub.emit('socket.send', 'talk', text);
    return true;
  };

  const onTimeout = (userId: string) => {
    data.lines.forEach(l => {
      if (l.u && l.u.toLowerCase() == userId) l.d = true;
    });
    if (userId == data.userId) vm.timeout = true;
    data.domVersion++;
    redraw();
  };

  const onReinstate = (userId: string) => {
    if (userId == data.userId) {
      vm.timeout = false;
      redraw();
    }
  };

  const onClear = () => {
    data.lines = [];
    data.domVersion++;
    redraw();
  };

  const onMessage = (line: Line) => {
    data.lines.push(line);
    const nb = data.lines.length;
    if (nb > maxLines) {
      data.lines.splice(0, nb - maxLines + maxLinesDrop);
      data.domVersion++;
    }
    redraw();
  };

  const onWriteable = (v: boolean) => {
    vm.writeable = v;
    redraw();
  };

  const onPermissions = (obj: Permissions) => {
    Object.assign(opts.permissions, obj);
    instanciateModeration();
    redraw();
  };

  function instanciateModeration() {
    if (!opts.permissions.timeout && !opts.permissions.local) moderation = undefined;
    else if (!moderation) {
      // reads opts.permissions live, so it can be kept across permission updates
      moderation = moderationCtrl({
        reasons: opts.timeoutReasons || [{ key: 'other', name: 'Inappropriate behavior' }],
        permissions: opts.permissions,
        redraw,
      });
      loadCssPath('chat.mod');
    }
  }
  instanciateModeration();

  const note = opts.noteId
    ? noteCtrl({
        id: opts.noteId,
        text: opts.noteText,
        redraw,
      })
    : undefined;

  const preset = presetCtrl({
    initialGroup: opts.preset,
    post,
    redraw,
  });

  const subs: [string, PubsubCallback][] = [
    ['socket.in.message', onMessage],
    ['socket.in.chat_timeout', onTimeout],
    ['socket.in.chat_reinstate', onReinstate],
    ['socket.in.chat_clear', onClear],
    ['chat.writeable', onWriteable],
    ['chat.permissions', onPermissions],
    ['palantir.toggle', palantir.enabled],
  ];
  subs.forEach(([eventName, callback]) => {
    li.pubsub.on(eventName, callback);
  });

  const destroy = () => {
    subs.forEach(([eventName, callback]) => {
      li.pubsub.off(eventName, callback);
    });
  };

  return {
    data,
    opts,
    vm,
    allTabs,
    setTab(t: Tab) {
      vm.tab = t;
      tabStorage.set(t);
      // It's a lame way to do it. Give me a break.
      if (t === 'discussion')
        requestIdleCallbackWithFallback(() =>
          document.querySelector<HTMLElement>('.mchat__say')?.focus(),
        );
      redraw();
    },
    moderation: () => moderation,
    note,
    preset,
    canPost,
    post,
    plugin: opts.plugin,
    setEnabled(v: boolean) {
      vm.enabled = v;
      if (!v) li.storage.set(chatEnabledKey, '1');
      else li.storage.remove(chatEnabledKey);
      redraw();
    },
    redraw,
    palantir,
    destroy,
  };
}
