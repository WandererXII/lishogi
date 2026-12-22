import { icons } from 'common/icons';
import { reverse } from 'common/string';
import { i18n } from 'i18n';
import Peer from 'peerjs';
import type { VNode } from 'snabbdom';
import type { Palantir, PalantirOpts, State } from '../interface';

function stateName(state: State): string {
  switch (state) {
    case 'on':
      return i18n('voiceChatOn');
    case 'off':
    case 'stopping':
      return i18n('voiceChatOff');
    case 'failed':
      return i18n('voiceChatFailed');
    default:
      return i18n('voiceChatConnecting');
  }
}

function main(opts: PalantirOpts): Palantir | undefined {
  const devices = navigator.mediaDevices;
  if (!devices) {
    alert(i18n('voiceChatRequiresMediaDevices'));
    return;
  }

  let state: State = 'off';
  let peer: any | undefined;
  let myStream: any | undefined;
  // peer IDs of the users lila-ws lists in this room: the only ones whose calls get answered
  let roomPeers = new Set<string>();
  let pendingCalls: any[] = [];

  // PeerJS errors that destroy or disconnect the peer for good
  const fatalErrors = [
    'browser-incompatible',
    'invalid-id',
    'invalid-key',
    'server-error',
    'socket-error',
    'socket-closed',
    'ssl-unavailable',
    'unavailable-id',
  ];

  function start() {
    setState('opening');
    const p = new Peer(peerIdOf(opts.uid));
    peer = p;
    p.on('open', () => {
      if (peer !== p) return;
      setState('getting-media');
      devices.getUserMedia({ video: false, audio: true }).then(
        (s: any) => {
          if (peer !== p) {
            s.getTracks().forEach((t: any) => {
              t.stop();
            });
            return;
          }
          myStream = s;
          setState('ready');
          window.lishogi.sound.say(
            { en: 'Voice chat is ready.', ja: 'ボイスチャットの準備が整いました' },
            true,
            true,
          );
          answerPendingCalls();
          ping();
        },
        err => {
          if (peer === p) fail(`Failed to get local stream: ${err}`);
        },
      );
    })
      .on('call', (call: any) => {
        if (findOpenConnectionTo(call.peer)) return;
        pendingCalls.push(call);
        answerPendingCalls();
        if (pendingCalls.includes(call)) {
          ping(); // the caller may have joined since our last ping
          setTimeout(() => {
            if (pendingCalls.includes(call)) {
              log(`reject call from ${call.peer}`);
              pendingCalls = pendingCalls.filter(c => c !== call);
              call.close();
            }
          }, 8000);
        }
      })
      .on('connection', c => {
        log(`Connected to: ${c.peer}`);
      })
      .on('disconnected', () => {
        if (peer !== p) return;
        if (state == 'stopping') destroyPeer();
        else {
          setState('opening', 'reconnect');
          p.reconnect();
        }
      })
      .on('close', () => log('peer.close'))
      .on('error', (err: any) => {
        log(`peer.error: ${err}`);
        if (peer === p && fatalErrors.includes(err?.type)) fail(`peer.error ${err.type}`);
      });
  }

  function answerPendingCalls() {
    if (!myStream) return;
    pendingCalls = pendingCalls.filter(call => {
      if (!roomPeers.has(call.peer)) return true;
      if (findOpenConnectionTo(call.peer)) call.close();
      else {
        setState('answering', call.peer);
        startCall(call);
        call.answer(myStream);
      }
      return false;
    });
  }

  function fail(msg: string) {
    log(msg);
    destroyPeer('failed');
    window.lishogi.sound.say(
      { en: 'Voice chat failed.', ja: 'ボイスチャットを開始できませんでした' },
      true,
      true,
    );
  }

  function startCall(call: any) {
    call
      .on('stream', () => {
        log('call.stream');
        setState('on', call.peer);
        window.lishogi.sound.say({ en: 'Connected', ja: '接続されました' }, true, true);
      })
      .on('close', () => {
        log('call.close');
        stopCall(call);
      })
      .on('error', (e: any) => {
        log(`call.error: ${e}`);
        stopCall(call);
      });
    closeOtherConnectionsTo(call.peer);
  }

  function stopCall(_: any) {
    if (!hasAnOpenConnection()) setState('ready', 'no call remaining');
  }

  function call(uid: string) {
    const peerId = peerIdOf(uid);
    if (
      peer &&
      myStream &&
      peer.id < peerId && // yes that's how we decide who calls who
      !findOpenConnectionTo(peerId)
    ) {
      setState('calling', peerId);
      startCall(peer.call(peerId, myStream));
    }
  }

  function stop() {
    if (peer && state != 'off') {
      setState('stopping');
      peer.disconnect();
    }
  }

  function log(msg: string) {
    console.log('[palantir]', msg);
  }

  function setState(s: State, msg = '') {
    log(`state: ${state} -> ${s} ${msg}`);
    state = s;
    opts.redraw();
  }

  // PeerJS IDs must match /^[A-Za-z0-9]+(?:[ _-][A-Za-z0-9]+)*$/
  // the hash keeps IDs of users like `a__b` and `a-b` apart
  function peerIdOf(uid: string) {
    const host = location.hostname;
    const hash = btoa(reverse(btoa(reverse(uid + host)))).replace(/[^A-Za-z0-9]/g, '');
    return `${host}-${uid}-${hash}`.replace(/[^A-Za-z0-9]+/g, '-');
  }

  function destroyPeer(s: State = 'off') {
    const p = peer;
    peer = undefined; // before destroy(), which emits 'disconnected'
    p?.destroy();
    if (myStream) {
      myStream.getTracks().forEach((t: any) => {
        t.stop();
      });
      myStream = undefined;
    }
    pendingCalls = [];
    setState(s);
  }

  function connectionsTo(peerId: any) {
    return peer?.connections[peerId] || [];
  }
  function findOpenConnectionTo(peerId: any) {
    return connectionsTo(peerId).find((c: any) => c.open);
  }
  function closeOtherConnectionsTo(peerId: any) {
    const conns = connectionsTo(peerId);
    for (let i = 0; i < conns.length - 1; i++) conns[i].close();
  }
  function closeDisconnectedCalls() {
    if (peer) {
      for (const otherPeer in peer.connections) {
        peer.connections[otherPeer].forEach((c: any) => {
          if (c.peerConnection && c.peerConnection.connectionState == 'disconnected') {
            log(`close disconnected call to ${c.peer}`);
            c.close();
            opts.redraw();
          }
        });
      }
    }
  }
  function allOpenConnections() {
    if (!peer) return [];
    const conns: any[] = [];
    for (const peerId in peer.connections) {
      const c = findOpenConnectionTo(peerId);
      if (c) conns.push(c);
    }
    return conns;
  }
  function hasAnOpenConnection() {
    return allOpenConnections().length > 0;
  }

  function ping() {
    if (peer) window.lishogi.pubsub.emit('socket.send', 'palantirPing');
  }

  window.lishogi.pubsub.on('socket.in.palantir', (uids: string[]) => {
    roomPeers = new Set(uids.map(peerIdOf));
    answerPendingCalls();
    uids.forEach(call);
  });
  window.lishogi.pubsub.on('palantir.toggle', v => {
    if (!v) stop();
  });

  start();
  setInterval(closeDisconnectedCalls, 1400);
  setInterval(ping, 5000);

  return {
    render: h => {
      const connections = allOpenConnections();
      return devices
        ? h(
            `div.mchat__tab.palantir.data-count.palantir-${state}`,
            {
              attrs: {
                'data-icon': icons.call,
                title: `${i18n('voiceChat')}: ${stateName(state)}`,
                'data-count': state == 'on' ? connections.length + 1 : 0,
              },
              hook: {
                insert(vnode: VNode) {
                  (vnode.elm as HTMLElement).addEventListener('click', () =>
                    peer ? stop() : start(),
                  );
                },
              },
            },
            state == 'on'
              ? connections.map(c =>
                  h(`audio.palantir__audio.${c.peer}`, {
                    attrs: { autoplay: true },
                    hook: {
                      insert(vnode: VNode) {
                        (vnode.elm as HTMLAudioElement).srcObject = c.remoteStream;
                      },
                    },
                  }),
                )
              : [],
          )
        : null;
    },
  };
}

window.lishogi.registerModule(__bundlename__, main);
