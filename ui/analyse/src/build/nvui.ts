import { type Prop, prop } from 'common/common';
import { bind, type MaybeVNodes } from 'common/snabbdom';
import * as game from 'game';
import type { Player } from 'game/interfaces';
import { i18n, i18nFormat, i18nPluralSame } from 'i18n';
import { renderTimeControl } from 'nvui/clock';
import { commands } from 'nvui/command';
import { Notify } from 'nvui/notify';
import { renderSetting } from 'nvui/setting';
import {
  renderBoard,
  renderHand,
  renderMove,
  renderPieces,
  type Style,
  styleSetting,
  supportedVariant,
  validUsi,
} from 'nvui/shogi';
import { replaceI18nPatterns } from 'shogi/advice';
import { colorName } from 'shogi/color-name';
import { engineNameFromCode } from 'shogi/engine-name';
import { usiToNotation } from 'shogi/notation';
import { h, type VNode } from 'snabbdom';
import { path as treePath } from 'tree';
import type AnalyseController from '../ctrl';
import type { AnalyseData } from '../interfaces';
import type GamebookPlayCtrl from '../study/gamebook/gamebook-play-ctrl';
import type { Feedback, State as GamebookState } from '../study/gamebook/gamebook-play-ctrl';
import type { StudyCtrl } from '../study/interfaces';

function main(redraw: Redraw) {
  const notify = new Notify(redraw);
  const moveStyle = styleSetting();
  let variantWarned = false;
  let lastChapterId: string | undefined;
  let lastLesson: LessonSeen | undefined;
  const analysisInProgress = prop(false);

  window.lishogi.pubsub.on('analysis.server.progress', (data: AnalyseData) => {
    if (data.analysis && !data.analysis.partial) notify.set(i18n('nvui:analysisComplete'));
  });

  return {
    render(ctrl: AnalyseController): VNode {
      const d = ctrl.data;
      const style = moveStyle.get();
      const variantNope = !supportedVariant(d.game.variant.key) && i18n('nvui:variantNotSupported');
      const chapter = ctrl.study?.currentChapter();
      if (chapter && lastChapterId && chapter.id !== lastChapterId)
        setTimeout(() => notify.set(i18nFormat('study:currentChapterX', chapter.name)), 0);
      const gamebook = ctrl.gamebookPlay();
      const lessonState = gamebook?.state;
      if (lessonState) {
        const key = `${ctrl.path}|${lessonState.feedback}`;
        if (lastLesson && key !== lastLesson.key && chapter?.id === lastChapterId) {
          const msg = lessonAnnouncement(ctrl, lessonState, lastLesson, style);
          if (msg) setTimeout(() => notify.set(msg), 0);
        }
        lastLesson = { key, feedback: lessonState.feedback, comment: lessonState.comment };
      } else lastLesson = undefined;
      lastChapterId = chapter?.id;
      if (variantNope && !variantWarned) {
        variantWarned = true;
        setTimeout(() => notify.set(variantNope), 3000);
      }
      const analysis = renderAcpl(ctrl, d.game.variant.key, style) || [
        requestAnalysisButton(ctrl, analysisInProgress, notify.set),
      ];

      return h('main.analyse', [
        h('div.nvui', [
          h('h1', i18n('nvui:textualRepresentation')),
          variantNope ? h('p', variantNope) : null,
          h('h2', i18n('nvui:gameInfo')),
          ...(['sente', 'gote'] as const).map(color =>
            h('p', [
              `${i18nFormat('nvui:xPlayer', colorName(color, ctrl.isHandicap()))}: `,
              renderPlayer(ctrl, playerByColor(d, color)),
            ]),
          ),
          h('p', `${d.game.rated ? i18n('rated') : i18n('casual')}`),
          ...(ctrl.study ? renderChapters(ctrl.study) : []),
          d.clock ? h('p', `${i18n('clock')}: ${renderTimeControl(d.clock)}`) : null,
          h('h2', i18n('nvui:moves')),
          h(
            'p.moves',
            {
              attrs: {
                role: 'log',
                'aria-live': 'off',
              },
            },
            renderMainline(
              ctrl.mainline,
              ctrl.path,
              ctrl.data.game.variant.key,
              style,
              revealedOf(ctrl),
              ctrl.plyOffset(),
            ),
          ),
          h('h2', i18n('nvui:pieces')),
          h('div.pieces', renderPieces(ctrl.shogiground.state.pieces, style)),
          h('h2', i18n('nvui:currentPosition')),
          h(
            'p.position',
            {
              attrs: {
                'aria-live': 'assertive',
                'aria-atomic': 'true',
              },
            },
            renderCurrentNode(
              ctrl.node,
              ctrl.nodeList[ctrl.nodeList.length - 2],
              ctrl.data.game.variant.key,
              style,
              ctrl.plyOffset(),
            ),
          ),
          ...(gamebook?.state ? renderLesson(ctrl, gamebook, notify.set, style) : []),
          h('h2', i18n('nvui:moveForm')),
          h(
            'form',
            {
              hook: {
                insert(vnode) {
                  const form = vnode.elm as HTMLFormElement;
                  const input = form.querySelector<HTMLInputElement>('.move')!;
                  input.value = '';
                  input.focus();
                  form.addEventListener('submit', onSubmit(ctrl, notify.set, moveStyle.get, input));
                },
              },
            },
            [
              h('label', [
                i18n('nvui:commandInput'),
                h('input.move', {
                  attrs: {
                    name: 'move',
                    type: 'text',
                    autocomplete: 'off',
                    autofocus: true,
                  },
                }),
              ]),
            ],
          ),
          notify.render(),
          ...(analysis.some(Boolean) ? [h('h2', i18n('computerAnalysis')), ...analysis] : []),
          h('h2', [i18n('nvui:board'), ' & ', i18n('nvui:hands')]),
          h(
            'pre.hand',
            renderHand(
              'top',
              ctrl.bottomColor(),
              ctrl.shogiground.state.hands.handMap,
              ctrl.data.game.variant.key,
              style,
            ),
          ),
          h(
            'pre.board',
            renderBoard(
              ctrl.shogiground.state.pieces,
              ctrl.bottomColor(),
              ctrl.data.game.variant.key,
              style,
            ),
          ),
          h(
            'pre.hand',
            renderHand(
              'bottom',
              ctrl.bottomColor(),
              ctrl.shogiground.state.hands.handMap,
              ctrl.data.game.variant.key,
              style,
            ),
          ),
          h('div.content', {
            hook: {
              insert: vnode => {
                const content = ctrl.opts.blindContent;
                if (!content) return;
                content.classList.remove('none');
                vnode.elm!.appendChild(content);
              },
            },
          }),
          h('h2', i18n('settings:settings')),
          h('label', [i18n('notationSystem'), renderSetting(moveStyle, ctrl.redraw)]),
          h('h2', i18n('keyboardShortcuts')),
          h('p', i18n('nvui:useArrowKeys')),
          h('h2', i18n('nvui:commands')),
          h('p', [
            i18n('nvui:typeInCommandInput'),
            h('br'),
            commands.piece.help(),
            h('br'),
            commands.scan.help(),
            h('br'),
          ]),
        ]),
      ]);
    },
  };
}

function onSubmit(
  ctrl: AnalyseController,
  notify: (txt: string) => void,
  style: () => Style,
  input: HTMLInputElement,
) {
  return (e: SubmitEvent) => {
    e.preventDefault();
    let command = input.value.trim();
    if (!command) return;

    if (isShortCommand(command)) command = `/${command}`;
    if (command[0] === '/') onCommand(ctrl, notify, command.slice(1), style());
    else {
      const usi = validUsi(command, ctrl.node.sfen, ctrl.data.game.variant.key);
      if (usi) ctrl.sendUsi(usi);
      else if (!supportedVariant(ctrl.data.game.variant.key))
        notify(i18n('nvui:variantNotSupported'));
      else notify(i18n('nvui:invalidCommand'));
    }
    input.value = '';
  };
}

const shortCommands = ['p', 's', 'scan'];

function isShortCommand(input: string): boolean {
  return shortCommands.includes(input.split(' ')[0].toLowerCase());
}

function onCommand(
  ctrl: AnalyseController,
  notify: (txt: string) => void,
  c: string,
  style: Style,
) {
  const pieces = ctrl.shogiground.state.pieces;
  const hands = ctrl.shogiground.state.hands.handMap;
  notify(
    commands.piece.apply(c, pieces, hands, style) ||
      commands.scan.apply(c, pieces, style, ctrl.data.game.variant.key) ||
      i18nFormat('nvui:invalidCommandX', c),
  );
}

const analysisGlyphs = ['?!', '?', '??'];

function renderAcpl(
  ctrl: AnalyseController,
  variant: VariantKey,
  style: Style,
): MaybeVNodes | undefined {
  const anal = ctrl.data.analysis;
  if (!anal) return undefined;
  const revealed = revealedOf(ctrl);
  const analysisNodes = ctrl.mainline.filter(
    (n, i) =>
      (n.glyphs || []).find(g => analysisGlyphs.includes(g.symbol)) &&
      revealed(treePath.fromNodeList(ctrl.mainline.slice(0, i + 1)), n),
  );
  const res: Array<VNode> = [];
  (['sente', 'gote'] as const).forEach(color => {
    const acpl = anal[color].acpl;
    const acplText =
      acpl !== undefined
        ? `${acpl} ACPL`
        : anal.partial
          ? i18n('nvui:acplPending')
          : i18n('nvui:acplUnavailable');
    res.push(
      h('h3', `${i18nFormat('nvui:xPlayer', colorName(color, ctrl.isHandicap()))}: ${acplText}`),
    );
    const nodes = analysisNodes.filter(n => (n.ply % 2 === 1) === (color === 'sente'));
    // placeholder + synced value: every listed move stays selectable from any position
    const current = nodes.some(n => n.ply === ctrl.node.ply) ? String(ctrl.node.ply) : '';
    const sync = (vnode: VNode) => {
      (vnode.elm as HTMLSelectElement).value = current;
    };
    res.push(
      h(
        'select',
        {
          hook: {
            insert(vnode) {
              sync(vnode);
              (vnode.elm as HTMLSelectElement).addEventListener('change', e => {
                const ply = Number.parseInt((e.target as HTMLSelectElement).value);
                if (Number.isNaN(ply)) return;
                ctrl.jumpToMain(ply);
                ctrl.redraw();
              });
            },
            postpatch: (_, vnode) => sync(vnode),
          },
        },
        [
          h('option', { attrs: { value: '', selected: current === '' } }, i18n('nvui:selectAMove')),
          ...nodes.map(node =>
            h(
              'option',
              {
                attrs: {
                  value: node.ply,
                  selected: node.ply === ctrl.node.ply,
                },
              },
              [
                node.ply - ctrl.plyOffset(),
                renderMove(node.usi, node.sfen, variant, style),
                renderComments(node, ctrl.mainline[ctrl.mainline.indexOf(node) - 1], variant),
              ].join(' '),
            ),
          ),
        ],
      ),
    );
  });
  return res;
}

function requestAnalysisButton(
  ctrl: AnalyseController,
  inProgress: Prop<boolean>,
  notify: (msg: string) => void,
) {
  if (inProgress()) return h('p', i18n('nvui:analysisInProgress'));
  if (ctrl.ongoing || ctrl.synthetic || !analysable(ctrl.data)) return undefined;
  if (!document.body.dataset.user) return h('p', i18n('youNeedAnAccountToDoThat'));
  return h(
    'button',
    {
      hook: bind('click', _ => {
        window.lishogi.xhr
          .text('POST', `/${ctrl.data.game.id}/request-analysis`)
          .then(() => {
            inProgress(true);
            notify(i18n('nvui:analysisInProgress'));
          })
          .catch((res: Response) => {
            notify(
              res?.status === 429
                ? i18n('study:analysisRequestDeclined')
                : i18n('nvui:cannotRunAnalysis'),
            );
          });
      }),
    },
    i18n('requestAComputerAnalysis'),
  );
}

// mirrors Game.analysable on the server
function analysable(d: AnalyseData): boolean {
  return (
    game.replayable(d) &&
    game.playedPlies(d) > 4 &&
    ['standard', 'minishogi', 'kyotoshogi'].includes(d.game.variant.key)
  );
}

function renderMainline(
  nodes: Tree.Node[],
  currentPath: Tree.Path,
  variant: VariantKey,
  style: Style,
  revealed: (path: Tree.Path, node: Tree.Node) => boolean,
  offset: number,
) {
  const res: Array<string | VNode> = [];
  let path: Tree.Path = '';
  nodes.forEach((node, i) => {
    if (!node.usi) return;
    path += node.id;
    if (!revealed(path, node)) return;
    const content: MaybeVNodes = [
      (node.ply - offset).toString(),
      renderMove(node.usi, node.sfen, variant, style),
    ];
    res.push(
      h(
        'move',
        {
          attrs: { p: path },
          class: { active: path === currentPath },
        },
        content.join(' '),
      ),
    );
    res.push(renderComments(node, nodes[i - 1], variant));
    res.push(', ');
    if (node.ply % 2 === 0) res.push(h('br'));
  });
  return res;
}

// mirrors the hidden rows of the normal tree view and gamebook play
function revealedOf(ctrl: AnalyseController): (path: Tree.Path, node: Tree.Node) => boolean {
  const study = ctrl.study;
  const gamebook = !!ctrl.gamebookPlay();
  const conceal = study?.data.chapter.conceal;
  return (path, node) =>
    treePath.contains(ctrl.path, path) ||
    (!gamebook && (conceal === undefined || !!study?.isChapterOwner() || node.ply <= conceal));
}

interface LessonSeen {
  key: string;
  feedback: Feedback;
  comment?: string;
}

function lessonText(ctrl: AnalyseController, text: string): string {
  return usiToNotation(
    ctrl.node,
    ctrl.nodeList[ctrl.nodeList.length - 2],
    ctrl.data.game.variant.key,
    replaceI18nPatterns(text),
  );
}

function lessonAnnouncement(
  ctrl: AnalyseController,
  state: GamebookState,
  prev: LessonSeen,
  style: Style,
): string | undefined {
  const comment = state.comment ? lessonText(ctrl, state.comment) : '';
  const join = (...parts: string[]) => parts.filter(Boolean).join('. ');
  switch (state.feedback) {
    case 'bad':
      return join(i18n('mistake'), comment);
    case 'good':
      // without a comment the ctrl moves on by itself
      return comment ? join(i18n('goodMove'), comment) : undefined;
    case 'end':
      return join(comment, i18n('learn:goldComplete'));
    default:
      return join(
        prev.feedback === 'good' && !prev.comment ? i18n('goodMove') : '',
        prev.feedback !== 'bad' && ctrl.node.usi
          ? renderMove(ctrl.node.usi, ctrl.node.sfen, ctrl.data.game.variant.key, style)
          : '',
        comment || i18n('study:playQuestion'),
      );
  }
}

function renderLesson(
  ctrl: AnalyseController,
  gamebook: GamebookPlayCtrl,
  notify: (msg: string) => void,
  style: Style,
): MaybeVNodes {
  const state = gamebook.state;
  const study = ctrl.study!;
  const defaultComments: Record<Feedback, string> = {
    play: i18n('study:playQuestion'),
    good: i18n('goodMove'),
    bad: i18n('mistake'),
    end: i18n('learn:goldComplete'),
  };
  const button = (label: string, onClick: () => void) =>
    h('button', { attrs: { type: 'button' }, on: { click: onClick } }, label);
  const solution = state.feedback === 'play' ? ctrl.node.children[0] : undefined;
  const nextChapter = state.feedback === 'end' ? study.nextChapter() : undefined;
  return [
    h('h2', i18n('study:interactiveLesson')),
    h(
      'p.comment',
      state.comment ? lessonText(ctrl, state.comment) : defaultComments[state.feedback],
    ),
    state.showHint && state.hint ? h('p.hint', lessonText(ctrl, state.hint)) : null,
    h('div.lesson-actions', [
      state.hint
        ? button(i18n('getAHint'), () => {
            gamebook.hint();
            if (gamebook.state.showHint && gamebook.state.hint)
              notify(lessonText(ctrl, gamebook.state.hint));
            ctrl.redraw();
          })
        : null,
      solution?.usi
        ? button(i18n('viewTheSolution'), () => {
            gamebook.solution();
            notify(
              `${i18n('solution')}: ${renderMove(solution.usi, solution.sfen, ctrl.data.game.variant.key, style)}`,
            );
          })
        : null,
      state.feedback === 'bad' ? button(i18n('retry'), gamebook.retry) : null,
      state.feedback === 'good' && state.comment ? button(i18n('next'), gamebook.next) : null,
      nextChapter ? button(i18n('next'), () => study.setChapter(nextChapter.id)) : null,
      state.feedback === 'end'
        ? button(i18n('storm:playAgain'), () => {
            ctrl.userJump('');
            ctrl.redraw();
          })
        : null,
    ]),
  ];
}

function renderChapters(study: StudyCtrl): MaybeVNodes {
  const current = study.currentChapter();
  const chapters = study.chapters.list();
  return [
    h('h2', i18nPluralSame('study:nbChapters', chapters.length)),
    current ? h('p', i18nFormat('study:currentChapterX', current.name)) : null,
    chapters.length > 1
      ? h(
          'ul.chapters',
          chapters.map((c, i) =>
            h(
              'li',
              { key: c.id },
              h(
                'button',
                {
                  attrs: {
                    type: 'button',
                    'aria-current': c.id === current?.id ? 'true' : false,
                  },
                  on: { click: () => study.setChapter(c.id) },
                },
                `${i + 1}. ${c.name}`,
              ),
            ),
          ),
        )
      : null,
  ];
}

function renderCurrentNode(
  node: Tree.Node,
  parentNode: Tree.Node | undefined,
  variant: VariantKey,
  style: Style,
  offset: number,
): string {
  return [
    node.usi
      ? `${node.ply - offset} ${renderMove(node.usi, node.sfen, variant, style)}`
      : i18n('initialPosition'),
    renderComments(node, parentNode, variant),
  ].join(' ');
}

function renderComments(
  node: Tree.Node,
  parentNode: Tree.Node | undefined,
  variant: VariantKey,
): string {
  if (!node.comments) return '';
  return (node.comments || []).map(c => renderComment(c, node, parentNode, variant)).join('. ');
}

function renderComment(
  comment: Tree.Comment,
  node: Tree.Node,
  parentNode: Tree.Node | undefined,
  variant: VariantKey,
): string {
  return usiToNotation(node, parentNode, variant, replaceI18nPatterns(comment.text));
}

function renderPlayer(ctrl: AnalyseController, player: Player) {
  return player.ai ? engineNameFromCode(player.aiCode, player.ai) : userHtml(ctrl, player);
}

function userHtml(ctrl: AnalyseController, player: Player) {
  const d = ctrl.data;
  const user = player.user;
  const perf = user ? user.perfs[d.game.perf] : null;
  const rating = player.rating ? player.rating : perf?.rating;
  const rd = player.ratingDiff;
  const ratingDiff = rd ? (rd > 0 ? `+${rd}` : rd < 0 ? `−${-rd}` : '') : '';
  return user
    ? h('span', [
        h(
          'a',
          {
            attrs: { href: `/@/${user.username}` },
          },
          user.title ? `${user.title} ${user.username}` : user.username,
        ),
        rating ? ` ${rating}` : '',
        ` ${ratingDiff}`,
      ])
    : player.name || i18n('anonymousUser');
}

function playerByColor(d: AnalyseData, color: Color) {
  return color === d.player.color ? d.player : d.opponent;
}

window.lishogi.registerModule(__bundlename__, main);
