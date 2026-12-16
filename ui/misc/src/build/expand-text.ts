import { loadPieceSpriteByVariant, loadScript } from 'common/assets';
import { defined } from 'common/common';
import { icons } from 'common/icons';
import { promote, roleToForsyth } from 'common/shogiops';
import { camelToKebab } from 'common/string';
import { isLight } from 'common/styles';
import { i18n } from 'i18n';
import { notationFiles, notationRanks } from 'shogi/notation';
import type { Api } from 'shogiground/api';
import type { DrawShape, DrawShapePiece } from 'shogiground/draw';
import { shogigroundDropDests, shogigroundMoveDests, usiToSquareNames } from 'shogiops/compat';
import { RULES } from 'shogiops/constants';
import type { Position } from 'shogiops/position/position';
import { handRoles, pieceCanPromote, pieceForcePromote } from 'shogiops/position/util';
import { forsythToRole, initialSfen, makeBoardSfen, makeHandsSfen, parseSfen } from 'shogiops/sfen';
import type { MoveOrDrop, Role, Rules } from 'shogiops/types';
import { isDrop, makeSquareName, parseSquareName, parseUsi } from 'shogiops/util';

type LinkType = 'youtube' | 'twitter' | 'game' | 'study';

interface Parsed {
  type: LinkType;
  src: string;
}
interface Candidate {
  element: HTMLAnchorElement;
  parent: HTMLElement;
  type: LinkType;
  src: string;
}

function toYouTubeEmbedUrl(url: string | undefined): Parsed | undefined {
  const m = url?.match(
    /(?:https?:\/\/)?(?:www\.)?(?:youtube\.com|youtu\.be)\/(?:watch)?(?:\?v=)?([^"&?/ ]{11})(?:\?|&|)(\S*)/i,
  );
  if (!m) return;
  let start = 0;
  m[2].split('&').forEach(p => {
    const s = p.split('=');
    if (s[0] === 't' || s[0] === 'start') {
      if (s[1].match(/^\d+$/)) start = Number.parseInt(s[1]);
      else {
        const n = s[1].match(/(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s)?/);
        start = n
          ? (Number.parseInt(n[1]) || 0) * 3600 +
            (Number.parseInt(n[2]) || 0) * 60 +
            (Number.parseInt(n[3]) || 0)
          : 0;
      }
    }
  });
  const params = `modestbranding=1&rel=0&controls=2&iv_load_policy=3&start=${start}`;
  return {
    type: 'youtube',
    src: `https://www.youtube.com/embed/${m[1]}?${params}`,
  };
}

function toTwitterEmbedUrl(url: string | undefined): Parsed | undefined {
  const m = url?.match(/(?:https?:\/\/)?(?:www\.)?(?:twitter\.com|x\.com)\/([^/]+\/status\/\d+)/i);
  return m
    ? {
        type: 'twitter',
        src: `https://twitter.com/${m[1]}`,
      }
    : undefined;
}

const domain = window.location.host;

// list of urls that get matched as game, because their length is 8
const denyList = [
  'training',
  'features',
  'timeline',
  'insights',
  'practice',
  'streamer',
  'analysis',
].map(p => `${domain}/${p}`);
function shouldSkipUrl(url: string) {
  return denyList.some(p => url.includes(p));
}

function toStudyEmbedUrl(url: string | undefined): Parsed | undefined {
  const studyRegex = new RegExp(`${domain}/study/(?:embed/)?(\\w{8})/(\\w{8})(#\\d+)?\\b`, 'i');
  const m = url?.match(studyRegex);
  return m ? { type: 'study', src: `/study/embed/${m[1]}/${m[2]}${m[3] || ''}` } : undefined;
}

function toGameEmbedUrl(url: string | undefined): Parsed | undefined {
  const gameRegex = new RegExp(
    `${domain}/(?:embed/)?(\\w{8})(?:(?:/(sente|gote))|\\w{4}|)(#\\d+)?\\b`,
    'i',
  );
  const m = url?.match(gameRegex);
  if (!m || !url || shouldSkipUrl(url)) return;

  let src = `/embed/${m[1]}`;
  if (m[2]) src += `/${m[2]}`; // orientation
  if (m[3]) src += m[3]; // ply hash

  return {
    type: 'game',
    src,
  };
}

function parseLink(a: HTMLAnchorElement): Parsed | undefined {
  if (a.href.replace(/^https?:\/\//, '') !== a.textContent?.replace(/^https?:\/\//, '')) return;
  return (
    toTwitterEmbedUrl(a.href) ||
    toYouTubeEmbedUrl(a.href) ||
    toStudyEmbedUrl(a.href) ||
    toGameEmbedUrl(a.href)
  );
}

function expandYoutube(a: Candidate) {
  const $iframe = $(
    `<div class="embed-wrap"><div class="embed"><iframe src="${a.src}" credentialless></iframe></div></div>`,
  );
  $(a.element).replaceWith($iframe);
  return $iframe;
}

function expandYoutubes(as: Candidate[], wait = 100) {
  wait = Math.min(1500, wait);
  const a = as.shift();
  if (a)
    expandYoutube(a)
      .find('iframe')
      .on('load', () => setTimeout(() => expandYoutubes(as, wait + 200), wait));
}

let twitterLoaded = false;
function expandTwitter(a: Candidate) {
  $(a.element).replaceWith(
    $(
      `<blockquote class="twitter-tweet" data-dnt="true" data-theme="${isLight ? 'light' : 'dark'}"><a href="${
        a.src
      }">${a.src}</a></blockquote>`,
    ),
  );
  if (!twitterLoaded) {
    twitterLoaded = true;

    // polyfill document.createElement so that iframes created by twitter get the `credentialless` attribute
    const originalCreateElement = document.createElement;
    document.createElement = function (this, ...args: Parameters<Document['createElement']>) {
      const element = originalCreateElement.apply(this, args);
      if (element instanceof HTMLIFrameElement) {
        (element as any).credentialless = true;
      }
      return element;
    };

    loadScript('https://platform.twitter.com/widgets.js');
  }
}

const expandAnalysis = (a: Candidate): HTMLIFrameElement => {
  const iframe = document.createElement('iframe');
  iframe.className = `analyse ${a.type}`;
  iframe.src = a.src;

  const embedDiv = document.createElement('div');
  embedDiv.className = 'embed embed--game';
  embedDiv.appendChild(iframe);

  const embedWrap = document.createElement('div');
  embedWrap.className = 'embed-wrap';
  embedWrap.appendChild(embedDiv);

  a.element.replaceWith(embedWrap);

  iframe.addEventListener('load', function () {
    window.lishogi.pubsub.emit('embed_loaded');
    if (this.contentDocument?.title.startsWith('404')) {
      this.style.height = '100px';
    }
  });

  iframe.addEventListener('mouseenter', function () {
    this.focus();
  });

  return iframe;
};

function expandStudies(studies: Candidate[], delay = 100): void {
  const currentStudy = studies.shift();
  const waitTime = Math.min(1500, delay);

  if (currentStudy) {
    const iframe = expandAnalysis(currentStudy);
    iframe.addEventListener('load', () => {
      setTimeout(() => {
        expandStudies(studies, waitTime + 200);
      }, waitTime);
    });
  }
}

const groupByParent = (games: Candidate[]): Candidate[][] => {
  const groups = new Map<HTMLElement | null, Candidate[]>();

  games.forEach(game => {
    const parent = game.parent;
    if (!groups.has(parent)) {
      groups.set(parent, []);
    }
    groups.get(parent)!.push(game);
  });

  return Array.from(groups.values());
};

const expandGames = (games: Candidate[]): void => {
  groupByParent(games).forEach(group => {
    if (group.length < 3) {
      group.forEach(expandAnalysis);
    } else {
      group.forEach(game => {
        game.element.title = 'Click to expand';
        game.element.classList.add('text');
        game.element.setAttribute('data-icon', icons.screenFull);

        game.element.addEventListener('click', e => {
          if (e.button === 0) {
            e.preventDefault();
            expandAnalysis(game);
          }
        });
      });
    }
  });
};

function getPieceDetails(char: string, variant: VariantKey): DrawShapePiece | undefined {
  const isSente = char === char.toUpperCase();
  const role = forsythToRole(variant)(char.toLowerCase());

  if (!role) return;

  return {
    role,
    color: isSente ? 'sente' : 'gote',
  };
}

function parseShape(s: string, variant: VariantKey): DrawShape | undefined {
  const token = s.trim();
  if (!token) return undefined;

  const defaultBrush = 'green';

  // p*1a, P*1a
  if (token.includes('*')) {
    const originalPieceChar = token.split('*')[0];
    const drop = parseUsi(`${originalPieceChar.toUpperCase()}*${token.slice(2)}`);

    if (drop && isDrop(drop)) {
      const piece = getPieceDetails(originalPieceChar, variant);

      if (piece) {
        return {
          orig: piece,
          dest: makeSquareName(drop.to),
          brush: defaultBrush,
        };
      }
    }
    return undefined;
  }

  // 1a1b, 2a3b+
  const usiMove = parseUsi(token);
  if (usiMove && 'from' in usiMove && usiMove.to) {
    return {
      orig: makeSquareName(usiMove.from),
      dest: makeSquareName(usiMove.to),
      description: usiMove.promotion ? '+' : undefined,
      brush: defaultBrush,
    };
  }

  // 1a, 9b
  const singleSquare = parseSquareName(token);
  if (defined(singleSquare)) {
    return {
      orig: makeSquareName(singleSquare),
      dest: makeSquareName(singleSquare),
      brush: defaultBrush,
    };
  }

  // 'p', 'P'
  if (token.length === 1) {
    const piece = getPieceDetails(token, variant);
    if (piece) {
      return {
        orig: piece,
        dest: piece,
        brush: defaultBrush,
      };
    }
  }

  return undefined;
}

function expandShogiLanguage() {
  document.querySelectorAll<HTMLPreElement>('pre > code.language-shogi').forEach(code => {
    const pre = code.parentElement as HTMLPreElement;

    const text = code.textContent ?? '';

    const variant = (text.match(/variant:\s*(.+)/)?.[1]?.trim() || 'standard') as Rules;
    if (!RULES.includes(variant)) return;

    const sfen = text.match(/sfen:\s*(.+)/)?.[1]?.trim() || initialSfen(variant);
    const mode = text.match(/^practice:[ \t]*(true|movement|mate)[ \t]*$/m)?.[1];
    const practice = variant === 'standard' && mode ? parseSfen(variant, sfen, false) : undefined;
    const orientation = (text.match(/orientation:\s*(.+)/)?.[1]?.trim() || 'sente') as Color;
    const lastMove = text.match(/lastMove:\s*(.+)/)?.[1]?.trim() as Usi;
    const shapes = text
      .match(/shapes:\s*(.+)/)?.[1]
      ?.trim()
      ?.split(',');

    loadPieceSpriteByVariant(variant);

    const miniBoardWrap = document.createElement('div');
    miniBoardWrap.className = 'mini-board-wrap';
    const miniBoard = document.createElement('div');
    miniBoard.className = `mini-board v-${variant}`;
    miniBoardWrap.appendChild(miniBoard);
    const wrap = document.createElement('div');
    wrap.className = 'sg-wrap';
    miniBoard.appendChild(wrap);

    const movement = practice?.isOk && mode === 'movement';
    if (movement) {
      const label = text.match(/^label:[ \t]*(.+)$/m)?.[1].trim();
      if (label) {
        const heading = document.createElement('strong');
        heading.textContent = label;
        miniBoardWrap.prepend(heading);
      }
      // Consecutive movement diagrams share a row for side-by-side comparisons.
      const previous = pre.previousElementSibling;
      if (previous?.classList.contains('movement-boards')) {
        previous.appendChild(miniBoardWrap);
        pre.remove();
      } else {
        const row = document.createElement('div');
        row.className = 'movement-boards';
        row.appendChild(miniBoardWrap);
        pre.replaceWith(row);
      }
    } else pre.replaceWith(miniBoardWrap);

    const sgApi = window.Shogiground(
      {
        sfen: {
          board: sfen.split(' ')[0],
          hands: sfen.split(' ')[2],
        },
        hands: {
          roles: handRoles(variant),
          inlined: !movement && variant !== 'chushogi',
        },
        forsyth: {
          fromForsyth: forsythToRole(variant),
          toForsyth: roleToForsyth(variant),
        },
        lastDests: usiToSquareNames(lastMove),
        orientation,
        coordinates: { enabled: true, files: notationFiles(), ranks: notationRanks() },
        viewOnly: !practice?.isOk,
        drawable: {
          enabled: false,
          visible: true,
        },
      },
      { board: wrap },
    );

    if (practice?.isOk && mode) enablePractice(sgApi, practice.value, miniBoardWrap, mode);
    if (shapes) sgApi.setAutoShapes(shapes.map(s => parseShape(s, variant)).filter(s => !!s));
  });
}

// Practice diagrams keep the same side to move, even after a capture.
function enablePractice(sg: Api, initial: Position, wrap: HTMLElement, mode: string) {
  let pos = initial;
  const { rules, turn } = initial;

  const result = document.createElement('output');
  if (mode === 'mate') wrap.appendChild(result);

  function update(move?: MoveOrDrop) {
    if (!move) {
      pos = initial;
      result.textContent = '';
    } else if (mode === 'movement' && !isDrop(move)) {
      // A lone piece keeps its original moves even on a mandatory promotion square.
      const piece = pos.board.pieceAt(move.from)!;
      pos = pos.update({ board: pos.board.withoutPieceAt(move.from).withPieceAt(move.to, piece) });
    } else if (mode === 'mate') {
      pos = pos.play(move);
      result.textContent =
        pos.outcome()?.result === 'checkmate' ? i18n('checkmate') : i18n('notACheckmate');
    } else pos = pos.play(move).update({ turn });

    sg.set({
      sfen: {
        board: makeBoardSfen(rules, pos.board),
        hands: makeHandsSfen(rules, pos.hands),
      },
      turnColor: pos.turn,
      checks: mode === 'mate' && pos.isCheck(),
      movable: { dests: shogigroundMoveDests(pos) },
      droppable: { dests: shogigroundDropDests(pos) },
      ...(!move && { lastDests: [] }),
    });
  }

  sg.set({
    activeColor: turn,
    premovable: { enabled: false },
    predroppable: { enabled: false },
    movable: {
      free: false,
      events: {
        after: (orig, dest, promotion) =>
          update({ from: parseSquareName(orig)!, to: parseSquareName(dest)!, promotion }),
      },
    },
    droppable: {
      free: false,
      events: {
        after: (piece, dest) => update({ role: piece.role as Role, to: parseSquareName(dest)! }),
      },
    },
    promotion:
      mode === 'movement'
        ? {}
        : {
            promotesTo: promote(rules),
            movePromotionDialog(orig, dest) {
              const from = parseSquareName(orig)!;
              const to = parseSquareName(dest)!;
              const piece = pos.board.pieceAt(from)!;
              return (
                pieceCanPromote(rules)(piece, from, to, pos.board.pieceAt(to)) &&
                !pieceForcePromote(rules)(piece, to)
              );
            },
            forceMovePromotion: (orig, dest) =>
              pieceForcePromote(rules)(
                pos.board.pieceAt(parseSquareName(orig)!)!,
                parseSquareName(dest)!,
              ),
          },
  });
  update();

  const reset = document.createElement('button');
  reset.type = 'button';
  reset.className = 'button button-empty text';
  reset.dataset.icon = icons.reload;
  reset.textContent = i18n('retry');
  reset.onclick = () => {
    sg.cancelMoveOrDrop();
    update();
  };
  wrap.classList.add('practice');
  wrap.appendChild(reset);
}

function configureSrc(url: string) {
  if (url.includes('://')) return url; // youtube, img, etc
  const parsed = new URL(url, window.location.href);
  const style = getComputedStyle(document.documentElement);

  const theme = document.body.dataset.boardTheme;
  if (theme) {
    parsed.searchParams.append('theme', theme);
    if (theme === 'custom') {
      const allVars = [
        'boardColor',
        'boardImg',
        'gridColor',
        // hands are transparent - so not needed
        // 'handsColor',
        // 'handsImg',
      ];
      for (const v of allVars) {
        let vv = style.getPropertyValue(`--custom-${camelToKebab(v)}`).trim();
        // the css value is `url(<img>)`, the embed expects the bare image url
        if (v === 'boardImg') vv = vv.replace(/^url\(\s*(['"]?)(.*)\1\s*\)$/i, '$2');
        if (vv && (v !== 'boardImg' || vv !== 'none')) parsed.searchParams.append(`t-${v}`, vv);
      }
      const gridWidth = document.body.className.match(/\bgrid-width-(\d)\b/)?.[1];
      if (gridWidth) parsed.searchParams.append('t-gridWidth', gridWidth);
    }
  }

  const addPieceSet = (variant: string, defaultPieceSet = 'ryoko_1kanji') => {
    const pieceSet = document.body.dataset[variant];
    if (pieceSet && pieceSet !== defaultPieceSet) parsed.searchParams.append(variant, pieceSet);
  };

  addPieceSet('pieceSet');
  addPieceSet('chuPieceSet');
  addPieceSet('kyoPieceSet');
  addPieceSet('dobutsuPieceSet', 'dobutsu');

  const bg = document.body.getAttribute('data-theme');
  if (bg) {
    parsed.searchParams.append('bg', bg);
    if (bg === 'custom') {
      if (document.documentElement.classList.contains('custom-light'))
        parsed.searchParams.append('bg-light', '1');
      const allVars = ['bgPage', 'font', 'accent', 'primary', 'secondary', 'brag', 'green', 'red'];
      for (const v of allVars) {
        const vv = style.getPropertyValue(`--custom-${camelToKebab(v)}`).trim();
        if (vv) parsed.searchParams.append(`bg-${v}`, vv);
      }
    }
  }

  const notation = document.body.getAttribute('data-notation');
  if (notation) parsed.searchParams.append('notation', notation);

  const colorName = document.body.getAttribute('data-color-name');
  if (colorName) parsed.searchParams.append('colorName', colorName);

  return parsed.href;
}

// YouTube, Twitter, studies, games
function main() {
  const as: Candidate[] = Array.from(document.querySelectorAll<HTMLAnchorElement>('.expand-text a'))
    .map((el: HTMLAnchorElement) => {
      if (el.classList.contains('parsed')) return false;
      else el.classList.add('parsed');

      const parsed = parseLink(el);
      if (!parsed) return false;
      return {
        element: el,
        parent: el.parentNode,
        type: parsed.type,
        src: configureSrc(parsed.src),
      };
    })
    .filter(a => a) as Candidate[];

  expandYoutubes(as.filter(a => a.type === 'youtube'));

  as.filter(a => a.type === 'twitter').forEach(expandTwitter);

  expandStudies(as.filter(a => a.type === 'study'));

  expandGames(as.filter(a => a.type === 'game'));

  try {
    expandShogiLanguage();
  } catch (err) {
    console.error(`Failed to parse shogi board - ${err}`);
  }
}

window.lishogi.registerModule(__bundlename__, main);
window.lishogi.ready.then(() => main());
