import { destroy, initOneWithState, update } from 'common/mini-board';
import * as status from 'game/status';
import { i18n } from 'i18n';
import { i18nVariant } from 'i18n/variant';
import { rankFromRating } from 'shogi/rank';
import { usernameVNodes } from 'shogi/username';
import { h, type VNode } from 'snabbdom';
import type SimulCtrl from '../ctrl';
import type { Pairing } from '../interfaces';

export default function (ctrl: SimulCtrl): VNode {
  return h('div.simul__games', ctrl.data.pairings.map(miniPairing(ctrl)));
}

const miniPairing = (ctrl: SimulCtrl) => (pairing: Pairing) => {
  const { game, player } = pairing;
  const isOver = game.status >= status.ids.aborted;
  const isHost = ctrl.createdByMe();
  const isMine = ctrl.isMyPairing(pairing);
  const hostTurn = !isOver && ctrl.isHostTurn(pairing);
  const myTurn = !isOver && (isHost ? hostTurn : isMine && !hostTurn);

  return h(
    'a.game',
    {
      key: game.id,
      class: { mine: isMine, todo: myTurn },
      attrs: {
        href: `/${game.id}/${game.orient}`,
      },
    },
    [
      h('div.row', { class: { turn: !isOver && !hostTurn } }, [
        h(
          'span.name-wrap',
          usernameVNodes({
            username: player.name,
            title: player.title,
            rank: player.rating && !player.provisional ? rankFromRating(player.rating) : undefined,
            countryCode: player.countryCode,
          }),
        ),
      ]),
      h(
        `span.mini-board.mini-board-${game.id}.parse-sfen.v-${game.variant}`,
        {
          game,
          hook: {
            insert: vnode => {
              initOneWithState(vnode.elm as HTMLElement, {
                sfen: game.sfen,
                orientation: game.orient,
                lastMove: game.lastMove,
                variant: game.variant,
                live: isOver ? undefined : game.id,
              });
            },
            // room reloads can carry a newer position than the board shows
            postpatch: (old, vnode) => {
              if (old.data?.game.sfen !== game.sfen)
                update(vnode.elm as HTMLElement, game.sfen, game.lastMove || undefined);
            },
            destroy: vnode => destroy(vnode.elm as HTMLElement),
          },
        },
        h('div.sg-wrap'),
      ),
      h('div.row', { class: { turn: hostTurn } }, [
        h('span.name-wrap', [
          isOver
            ? result(pairing, isHost, isMine)
            : myTurn
              ? h('strong.my-turn', i18n('yourTurn'))
              : isHost
                ? i18n('you')
                : ctrl.data.host.gameId === game.id
                  ? i18n('hostIsHere')
                  : i18n('host'),
          ctrl.data.variants.length > 1 ? ` · ${i18nVariant(game.variant)}` : undefined,
        ]),
      ]),
    ],
  );
};

const result = ({ game, hostColor }: Pairing, isHost: boolean, isMine: boolean): VNode => {
  if (!game.winner)
    return h('strong', game.status === status.ids.aborted ? i18n('gameAborted') : i18n('draw'));
  const hostWon = game.winner === hostColor;
  if (isHost || isMine) {
    const won = hostWon === isHost;
    return h(`strong.${won ? 'win' : 'loss'}`, won ? i18n('youWon') : i18n('youLost'));
  }
  return h(`strong.${hostWon ? 'win' : 'loss'}`, hostWon ? i18n('hostWon') : i18n('hostLost'));
};
