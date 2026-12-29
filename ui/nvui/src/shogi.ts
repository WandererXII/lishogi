import { useJapanese } from 'common/common';
import { roleToForsyth } from 'common/shogiops';
import { i18n } from 'i18n';
import { toMoveOrDrop } from 'keyboard-move/util';
import { allKeys, files, ranks } from 'shogiground/constants';
import { boardToSfen } from 'shogiground/sfen';
import type { Hands, Pieces } from 'shogiground/types';
import { opposite } from 'shogiground/util';
import { usiToSquareNames } from 'shogiops/compat';
import { makeKifBoard } from 'shogiops/notation/game/kif';
import { numberToKanji } from 'shogiops/notation/util';
import { dimensions, handRoles } from 'shogiops/position/util';
import { parseBoardSfen, parseSfen, pieceToForsyth } from 'shogiops/sfen';
import type { Piece, Role, SquareName } from 'shogiops/types';
import { isDrop, makeUsi, parseUsi } from 'shogiops/util';
import { h, type VNode } from 'snabbdom';
import { makeSetting, type Setting } from './setting';

export type Style = 'usi' | 'literate' | 'nato' | 'anna' | 'japanese';

const supportedVariants: VariantKey[] = [
  'standard',
  'minishogi',
  'annanshogi',
  'kyotoshogi',
  'checkshogi',
  'dobutsu',
];

export function supportedVariant(key: VariantKey): boolean {
  return supportedVariants.includes(key);
}

export function styleSetting(): Setting<Style> {
  return makeSetting<Style>({
    choices: [
      ['usi', 'USI: pawn, 7g, 7f'],
      ['literate', 'Literate: pawn, 7 g 7 f'],
      ['anna', 'Anna: pawn, 7 gustav 3 felix'],
      ['nato', 'Nato: pawn, 7 golf 3 foxtrot'],
      ['japanese', 'Japanese: ７ 七 ３ 六'],
    ],
    default: useJapanese() ? 'japanese' : 'anna',
    storage: window.lishogi.storage.make('nvui.moveNotation'),
  });
}

// sfen of node, therefore after usi was performed
export function renderMove(
  usi: Usi | undefined,
  sfen: Sfen,
  variant: VariantKey,
  style: Style,
): string {
  if (!usi) return '';
  const pos = parseSfen(variant, sfen, false);
  const move = parseUsi(usi);
  if (pos.isErr || !move) return '';
  const piece = pos.value.board.pieceAt(move.to)!;
  const role = renderRole(piece.role, style);
  const squares = usiToSquareNames(usi).map(k => renderKey(k, style));
  const text = isDrop(move) ? `${role} * ${squares[0]}` : [role, ...squares].join(' ');
  return pos.value.isCheck() ? `${text}, ${i18n('check')}` : text;
}

export function renderPieces(pieces: Pieces, style: Style): VNode {
  return h(
    'div',
    (['sente', 'gote'] as const).map(color => {
      const lists: any = [];
      const roles: Role[] = [
        'king',
        'rook',
        'bishop',
        'knight',
        'pawn',
        'gold',
        'silver',
        'lance',
        'tokin',
        'promotedsilver',
        'promotedknight',
        'promotedlance',
        'horse',
        'dragon',
      ];
      roles.forEach(role => {
        const keys: SquareName[] = [];
        for (const [key, piece] of pieces) {
          if (piece.color === color && piece.role === role) keys.push(key);
        }
        let name: string;
        if (style === 'japanese') name = rolesJP[role];
        else name = `${renderRole(role, style)}${keys.length > 1 ? 's' : ''}`;
        if (keys.length) lists.push([name, ...keys]);
      });
      return h('div', [
        h('h3', `${renderColor(color, style)} pieces:`),
        ...lists
          .map(
            (l: any) =>
              `${l[0]}: ${l
                .slice(1)
                .map((k: Key) => renderKey(k, style))
                .join(', ')}`,
          )
          .join(', '),
      ]);
    }),
  );
}

export function renderPieceKeys(pieces: Pieces, hands: Hands, p: string, style: Style): string {
  const role = letterToRole(p);
  if (!role) return 'Invalid piece';
  const color = p === p.toUpperCase() ? 'sente' : 'gote';
  const res: Key[] = [];
  for (const [k, piece] of pieces) {
    if (piece && piece.color === color && piece.role === role) res.push(k);
  }
  const handStr = `${hands.get(color)?.get(role) || 'none'} in hand`;
  return `${renderPiece(color, role, style)}: ${
    res.length ? res.map(k => renderKey(k, style)).join(', ') : 'none'
  }; ${handStr}`;
}

export function renderPiecesOn(pieces: Pieces, rankOrFileOrBoth: string, style: Style): string {
  const res: string[] = [];
  for (const k of allKeys) {
    if (k.includes(rankOrFileOrBoth)) {
      const piece = pieces.get(k) as Piece | undefined;
      if (piece) res.push(`${renderKey(k, style)} ${renderPiece(piece.color, piece.role, style)}`);
    }
  }
  return res.length ? res.join(', ') : 'blank';
}

export function renderHand(
  position: 'top' | 'bottom',
  pov: Color,
  hands: Hands,
  variant: VariantKey,
  style: Style,
): string {
  let handStr = '';
  const bottom = style === 'japanese' ? 'sente' : pov;
  const color = position === 'top' ? opposite(bottom) : bottom;
  const hand = hands.get(color);
  if (!hand) return '-';
  for (const role of handRoles(variant)) {
    const forsyth = pieceToForsyth(variant)({ color, role });
    if (forsyth) {
      const senteCnt = hand.get(role);
      if (senteCnt) handStr += senteCnt > 1 ? senteCnt.toString() + forsyth : forsyth;
    }
  }
  return `${renderColor(color, style)}: ${handStr || '-'}`;
}

export function renderBoard(pieces: Pieces, pov: Color, variant: VariantKey, style: Style): string {
  if (style === 'japanese') {
    const boardSfen = boardToSfen(pieces, dimensions(variant), roleToForsyth(variant));
    const board = parseBoardSfen(variant, boardSfen);
    if (board.isOk) return makeKifBoard(variant, board.value);
  }
  const reversedFiles = [...files].slice(0, dimensions(variant).files).reverse();
  const board = [[' ', ...reversedFiles, ' ']];
  for (const rank of ranks.slice(0, dimensions(variant).ranks)) {
    const line: string[] = [];
    for (const file of reversedFiles) {
      const key = (file + rank) as Key;
      const piece = pieces.get(key) as Piece;
      if (piece) {
        const letter = pieceToForsyth(variant)(piece)!;
        line.push(letter);
      } else line.push('-');
    }
    board.push([`${rank}`, ...line, `${rank}`]);
  }
  board.push([' ', ...reversedFiles, ' ']);
  if (pov === 'gote') {
    board.reverse();
    board.forEach(r => {
      r.reverse();
    });
  }
  return board.map(line => line.join(' ')).join('\n');
}

export function validUsi(moveString: string, sfen: Sfen, variant: VariantKey): Usi | undefined {
  const pos = parseSfen(variant, sfen, false);
  if (pos.isOk) {
    const move = toMoveOrDrop(moveString.toLowerCase(), pos.value);
    if (move) return makeUsi(move);
  }
  return undefined;
}

function letterToRole(l: string): Role | undefined {
  switch (l.toUpperCase()) {
    case 'P':
      return 'pawn';
    case 'R':
      return 'rook';
    case 'B':
      return 'bishop';
    case 'L':
      return 'lance';
    case 'N':
      return 'knight';
    case 'S':
      return 'silver';
    case 'G':
      return 'gold';
    case 'K':
      return 'king';
    case '+P':
    case 'T':
      return 'tokin';
    case '+R':
    case 'D':
      return 'dragon';
    case '+B':
    case 'H':
      return 'horse';
    case '+L':
      return 'promotedlance';
    case '+N':
      return 'promotedknight';
    case '+S':
      return 'promotedsilver';
    default:
      return undefined;
  }
}

const rolesJP: { [letter: string]: string } = {
  pawn: '歩',
  rook: '飛',
  knight: '桂',
  bishop: '角',
  king: '王',
  gold: '金',
  silver: '銀',
  lance: '香',
  tokin: 'と',
  promotedsilver: '成銀',
  promotedknight: '成桂',
  promotedlance: '成香',
  horse: '馬',
  dragon: '龍',
};

const colorsJP = {
  sente: '先手',
  gote: '後手',
};

function renderColor(c: Color, s: Style): string {
  if (s === 'japanese') return colorsJP[c];
  else return c;
}

function renderRole(r: Role, s: Style): string {
  if (s === 'japanese') return rolesJP[r];
  else return r.replace(/^promoted/, 'promoted ');
}

function renderPiece(c: Color, r: Role, s: Style): string {
  return `${renderColor(c, s)} ${renderRole(r, s)}`;
}

const nato: { [letter: string]: string } = {
  a: 'alpha',
  b: 'bravo',
  c: 'charlie',
  d: 'delta',
  e: 'echo',
  f: 'foxtrot',
  g: 'golf',
  h: 'hotel',
  i: 'india',
  j: 'juliett',
  k: 'kilo',
  l: 'lima',
};
const anna: { [letter: string]: string } = {
  a: 'anna',
  b: 'bella',
  c: 'cesar',
  d: 'david',
  e: 'eva',
  f: 'felix',
  g: 'gustav',
  h: 'hector',
  i: 'ivan',
  j: 'julia',
  k: 'karl',
  l: 'leon',
};

function renderFile(f: string, style: Style): string {
  if (style === 'japanese')
    return f.replace(/\d/g, d => String.fromCharCode(d.charCodeAt(0) + 0xfee0));
  else return f;
}

function renderRank(f: string, style: Style): string {
  if (style === 'japanese') return numberToKanji(f.toLowerCase().charCodeAt(0) - 96);
  else if (style === 'nato') return nato[f];
  else if (style === 'anna') return anna[f];
  else return f;
}

function renderKey(key: Key, style: Style): string {
  if (style === 'usi') return key;
  else return `${renderFile(key.slice(0, -1), style)} ${renderRank(key.slice(-1), style)}`;
}
