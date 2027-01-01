import { flatpickr } from 'common/assets';
import { modal } from 'common/modal';
import type { MaybeVNode } from 'common/snabbdom';
import { i18n, i18nFormat, i18nPluralSame } from 'i18n';
import { colorName } from 'shogi/color-name';
import { colors } from 'shogiground/constants';
import { opposite } from 'shogiground/util';
import { h, type VNode } from 'snabbdom';
import type TournamentController from '../../../ctrl';
import type { NewArrangement } from '../../../interfaces';
import { arrangementHasUser, arrangementMinDate, flatpickrConfig } from '../../util';
import { renderGames } from '../arrangements';

let fInstance: any = null;

export function arrangementFormModal(ctrl: TournamentController): MaybeVNode {
  const arr = ctrl.newArrangement;
  if (!arr) return;
  const nbGames = ctrl.data.standing.arrangements.length;
  const isFull = nbGames >= ctrl.data.maxGames! && !arr.id;

  return modal({
    class: 'tour-modal',
    key: 'arrangement-form',
    onClose: () => ctrl.showOrganizerArrangement(undefined),
    content: [
      h('h2.tour-modal__title', formTitle(arr)),
      isFull
        ? h('div.empty-tab', i18nFormat('maxGamesReachedX', i18nPluralSame('nbGames', nbGames)))
        : arrangementForm(ctrl, arr),
    ],
  });
}

function formTitle(arr: NewArrangement): string {
  if (!arr.id) return i18n('createAGame');
  const name = arr.origin?.name;
  return name ? `${i18n('edit')} - ${name}` : i18n('edit');
}

const arrangementForm = (ctrl: TournamentController, state: NewArrangement): MaybeVNode => {
  const isNew = !state.id;
  const canSubmit = !ctrl.data.isFinished;
  const hasGame = !!state.gameId;

  const user1Id = state.user1?.id;
  const user2Id = state.user2?.id;
  const gamesBetweenUsers =
    user1Id && user2Id
      ? ctrl.data.standing.arrangements.filter(
          a => arrangementHasUser(a, user1Id) && arrangementHasUser(a, user2Id),
        )
      : undefined;

  const updateState = <K extends keyof NewArrangement>(
    key: K,
    value: NewArrangement[K],
    redraw = false,
  ) => {
    state[key] = value;
    if (redraw) ctrl.redraw();
  };
  const updateStateWithValidity = <K extends keyof NewArrangement>(
    key: K,
    value: NewArrangement[K],
    elm: HTMLInputElement,
  ) => {
    if (elm.checkValidity()) updateState(key, value);
  };
  const updatePoints = (key: 'w' | 'd' | 'l', elm: HTMLInputElement) => {
    const p = state.points || { ...ctrl.defaultArrangementPoints };
    const v = Number.parseInt(elm.value) || 0;
    // Arrangement.Points.max
    if (elm.checkValidity() && v <= 100) p[key] = v;
    else elm.value = p[key].toString();
    state.points = p;
  };

  const handleSubmit = () => {
    const arrangement = {
      id: state.id,
      user1: state.user1?.id,
      user2: state.user2?.id,
      name: state.name || undefined,
      color: state.color ? state.color === 'sente' : undefined,
      points: state.points ? `${state.points.l};${state.points.d};${state.points.w}` : undefined,
      scheduledAt: state.scheduledAt ? new Date(state.scheduledAt).getTime() : undefined,
    };
    ctrl.newArrangementSettings({
      points: state.points,
    });
    ctrl.socket.send('arrangement-organizer', arrangement);
    ctrl.showOrganizerArrangement(undefined);
  };

  const u1Disabled = !isNew && !!state.origin?.user1?.id;
  const u2Disabled = !isNew && !!state.origin?.user2?.id;

  return h('div.organizer-arrangement', [
    h('div.field-wrap.name', [
      h('label', i18n('tourArrangements:gameName')),
      h('input', {
        attrs: { type: 'text', value: state.name || '', maxlength: 30 },
        on: {
          input: (e: Event) => {
            const elm = e.target as HTMLInputElement;
            updateStateWithValidity('name', elm.value, elm);
          },
        },
      }),
    ]),
    h('div.field-wrap.players', [
      h('label', i18n('players')),
      h('div.sides', [
        h(
          'select',
          {
            attrs: {
              disabled: u1Disabled,
            },
            class: {
              disabled: u1Disabled,
            },
            on: {
              change: (e: Event) => {
                const id = (e.target as HTMLInputElement).value;
                updateState('user1', id ? { id } : undefined, true);
              },
            },
          },
          playerOptions(ctrl, state.user1?.id, state.user2?.id),
        ),
        h(
          'select',
          {
            attrs: {
              disabled: u2Disabled,
            },
            class: {
              disabled: u2Disabled,
            },
            on: {
              change: (e: Event) => {
                const id = (e.target as HTMLInputElement).value;
                updateState('user2', id ? { id } : undefined, true);
              },
            },
          },
          playerOptions(ctrl, state.user2?.id, state.user1?.id),
        ),
      ]),
      h('div.sides.color-wrap', [
        h(
          'select',
          {
            key: state.color,
            class: {
              disabled: hasGame,
            },
            attrs: { value: state.color || '', disabled: hasGame },
            on: {
              change: (e: Event) =>
                updateState(
                  'color',
                  (e.target as HTMLInputElement).value as Color | undefined,
                  true,
                ),
            },
          },
          colorOptions(state.color, false),
        ),
        h(
          'select',
          {
            key: state.color,
            class: {
              disabled: hasGame,
            },
            attrs: { value: state.color ? opposite(state.color) : '', disabled: hasGame },
            on: {
              change: (e: Event) =>
                updateState(
                  'color',
                  (e.target as HTMLInputElement).value as Color | undefined,
                  true,
                ),
            },
          },
          colorOptions(state.color, true),
        ),
      ]),
    ]),
    h('div.field-wrap.points', [
      h(
        'label',
        {
          attrs: {
            title: `${i18n('victory')}/${i18n('draw')}/${i18n('defeat')}`,
          },
        },
        i18n('tourArrangements:pointsWDL'),
      ),
      h(
        'div.points-wrap',
        (['w', 'd', 'l'] as const).map(key =>
          h('input', {
            class: {
              disabled: hasGame,
            },
            attrs: {
              type: 'text',
              disabled: hasGame,
              inputmode: 'numeric',
              pattern: '[0-9]*',
              value: (state.points || ctrl.defaultArrangementPoints)[key],
            },
            on: { input: (e: Event) => updatePoints(key, e.target as HTMLInputElement) },
          }),
        ),
      ),
    ]),
    h('div.field-wrap.scheduled-at', [
      h('label', i18n('tourArrangements:scheduledAt')),
      h('input.flatpickr', {
        class: {
          disabled: hasGame,
        },
        attrs: {
          disabled: hasGame,
          placeholder: i18n('search:date'),
        },
        hook: {
          insert: (node: VNode) => {
            flatpickr().then(() => {
              fInstance = window.flatpickr(node.elm as HTMLInputElement, {
                ...flatpickrConfig,
                minDate: arrangementMinDate(ctrl),
                maxDate: ctrl.dateToFinish,
                onChange: dates => {
                  state.scheduledAt = dates[0]?.getTime();
                  ctrl.redraw();
                },
              });
              if (state.scheduledAt) {
                const scheduledDate = new Date(state.scheduledAt);
                fInstance.setDate(scheduledDate, false);
                fInstance.altInput.value = scheduledDate.toLocaleString();
              }
            });
          },
          destroy: () => {
            if (fInstance) fInstance.destroy();
            fInstance = null;
          },
        },
      }),
    ]),
    h('div.form-buttons', [
      isNew ? null : hasGame ? annulButton(ctrl, state) : deleteButton(ctrl, state),
      h(
        'button.button',
        {
          on: { click: handleSubmit },
          attrs: { disabled: !canSubmit },
          class: { disabled: !canSubmit },
        },
        isNew ? i18n('createAGame') : i18n('save'),
      ),
    ]),
    isNew && gamesBetweenUsers?.length
      ? h('div.games-between', [
          h('h3', i18n('tourArrangements:existingGamesBetweenPlayers')),
          renderGames(ctrl, gamesBetweenUsers),
        ])
      : null,
  ]);
};

function annulButton(ctrl: TournamentController, state: NewArrangement): VNode {
  return h(
    'button.button.button-empty.button-red',
    {
      attrs: { disabled: !!ctrl.data.isFinished },
      class: { disabled: !!ctrl.data.isFinished },
      on: {
        click: () => {
          if (confirm(`${i18n('tourArrangements:annulResults')} - ${i18n('notReversible')}`)) {
            ctrl.annulGame(state.id!, state.gameId);
            ctrl.showOrganizerArrangement(undefined);
          }
        },
      },
    },
    i18n('tourArrangements:annulResults'),
  );
}

function deleteButton(ctrl: TournamentController, state: NewArrangement): VNode {
  return h(
    'button.button.button-empty.button-red',
    {
      attrs: { disabled: !!ctrl.data.isFinished },
      class: { disabled: !!ctrl.data.isFinished },
      on: {
        click: () => {
          if (confirm(`${i18n('delete')} - ${i18n('notReversible')}`)) {
            ctrl.socket.send('arrangement-delete', { id: state.id });
            ctrl.showOrganizerArrangement(undefined);
          }
        },
      },
    },
    i18n('delete'),
  );
}

function colorOptions(stateColor: Color | undefined, flip: boolean) {
  return [
    h('option', { attrs: { value: '', selected: !stateColor } }, i18n('randomColor')),
    ...colors.map(color => {
      const realColor = flip ? opposite(color) : color;
      return h(
        'option',
        { attrs: { value: realColor, selected: stateColor === realColor } },
        colorName(color, false),
      );
    }),
  ];
}

function playerOptions(
  ctrl: TournamentController,
  selectedUserId: string | undefined,
  otherUserId: string | undefined,
) {
  return [
    h('option', { attrs: { value: '', selected: !selectedUserId } }),
    ...ctrl.data.standing.players.map(player => {
      return h(
        'option',
        {
          attrs: {
            value: player.id,
            selected: player.id === selectedUserId,
            disabled: player.id === otherUserId || !!player.withdraw,
          },
        },
        player.name,
      );
    }),
  ];
}
