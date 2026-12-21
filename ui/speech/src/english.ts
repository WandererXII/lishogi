// letters of western notations, per variant
function westernRoles(variant: VariantKey): Record<string, string> {
  if (variant === 'dobutsu')
    return {
      // western, then USI drop letters
      C: 'chick',
      P: 'chick',
      E: 'elephant',
      B: 'elephant',
      G: 'giraffe',
      R: 'giraffe',
      H: 'hen',
      L: 'lion',
    };
  const roles: Record<string, string> = {
    P: 'pawn',
    L: 'lance',
    N: 'knight',
    S: 'silver',
    G: 'gold',
    B: 'bishop',
    R: 'rook',
    K: 'king',
  };
  if (variant === 'kyotoshogi') roles.T = 'tokin';
  if (variant === 'chushogi')
    Object.assign(roles, {
      H: 'horse',
      D: 'dragon',
      FL: 'leopard',
      C: 'copper',
      DE: 'elephant',
      RC: 'chariot',
      BT: 'tiger',
      Kr: 'kirin',
      Ph: 'phoenix',
      SM: 'side mover',
      VM: 'vertical mover',
      Ln: 'lion',
      FK: 'queen',
      GB: 'go-between',
    });
  return roles;
}

// short and full kanji of Japanese, Kawasaki and KIF notations
const kanjiRoles: Record<string, string> = {
  歩: 'pawn',
  歩兵: 'pawn',
  香: 'lance',
  香車: 'lance',
  桂: 'knight',
  桂馬: 'knight',
  銀: 'silver',
  銀将: 'silver',
  金: 'gold',
  金将: 'gold',
  角: 'bishop',
  角行: 'bishop',
  飛: 'rook',
  飛車: 'rook',
  と: 'promoted pawn',
  と金: 'promoted pawn',
  成香: 'promoted lance',
  成桂: 'promoted knight',
  成銀: 'promoted silver',
  馬: 'horse',
  龍馬: 'horse',
  龍: 'dragon',
  龍王: 'dragon',
  玉: 'king',
  王: 'king',
  玉将: 'king',
  豹: 'leopard',
  猛豹: 'leopard',
  銅: 'copper',
  銅将: 'copper',
  象: 'elephant',
  醉象: 'elephant',
  反: 'chariot',
  反車: 'chariot',
  虎: 'tiger',
  盲虎: 'tiger',
  麒: 'kirin',
  麒麟: 'kirin',
  鳳: 'phoenix',
  鳳凰: 'phoenix',
  横: 'side mover',
  横行: 'side mover',
  竪: 'vertical mover',
  竪行: 'vertical mover',
  獅: 'lion',
  獅子: 'lion',
  奔: 'queen',
  奔王: 'queen',
  仲: 'go-between',
  仲人: 'go-between',
  駒: 'white horse',
  白駒: 'white horse',
  小角: 'promoted bishop',
  金飛車: 'promoted rook',
  太: 'prince',
  太子: 'prince',
  鯨: 'whale',
  鯨鯢: 'whale',
  鹿: 'stag',
  飛鹿: 'stag',
  猪: 'boar',
  奔猪: 'boar',
  牛: 'ox',
  飛牛: 'ox',
  鷹: 'falcon',
  角鷹: 'falcon',
  鷲: 'eagle',
  飛鷲: 'eagle',
  // dobutsu
  ひよこ: 'chick',
  ぞう: 'elephant',
  きりん: 'giraffe',
  にわとり: 'hen',
  ライオン: 'lion',
};

const symbols: Record<string, string> = {
  '-': '',
  '(': '',
  ')': '',
  '（': '',
  '）': '',
  '　': '',
  ' ': '',
  '\n': '',
  '・': '',
  一歩目: '',
  二歩目: '',
  '←': 'from',
  '*': 'drop',
  打: 'drop',
  x: 'takes',
  'x!': 'takes in place',
  居喰い: 'takes in place',
  居食い: 'takes in place',
  '--': 'pass',
  じっと: 'pass',
  '+': 'promotes',
  成: 'promotes',
  ナル: 'promotes',
  '=': 'unpromotes',
  不成: 'unpromotes',
  同: 'same destination',
  仝: 'same destination',
  左: 'left',
  右: 'right',
  上: 'up',
  行: 'up',
  引: 'down',
  下: 'down',
  寄: 'sideways',
  直: 'straight',
  中: 'middle',
  跳: 'jump',
};

const zodiac = '子丑寅卯辰巳午未申酉戌亥';
const kanjiRanks = ['一', '二', '三', '四', '五', '六', '七', '八', '九', '十', '十一', '十二'];

// ７六, 1２十一 (chushogi KIF), 辰八 (yorozuya)
const japaneseSquare = new RegExp(
  `([1-9１-９][0-9０-９]?|[${zodiac}])(十[一二]?|[一二三四五六七八九])`,
  'y',
);
// 7f, 12a
const engineSquare = /(\d\d?)([a-l])/y;
// 76, 2b (chushogi, 2-11)
const numberSquare = /([1-9a-c])([1-9a-c])/y;

function fileNumber(str: string): string {
  const zodiacIndex = zodiac.indexOf(str);
  if (zodiacIndex >= 0) return `${zodiacIndex + 1}`;
  return str
    .split('')
    .map(c => (c >= '０' && c <= '９' ? String.fromCharCode(c.charCodeAt(0) - 0xfee0) : c))
    .join('');
}

function hexNumber(c: string): string {
  return c >= 'a' ? `${c.charCodeAt(0) - 87}` : c;
}

function matchSquare(md: string, i: number, engine: boolean): [string, number] | undefined {
  for (const reg of engine ? [japaneseSquare, engineSquare] : [japaneseSquare, numberSquare]) {
    reg.lastIndex = i;
    const m = reg.exec(md);
    if (m)
      return [
        reg === japaneseSquare
          ? `${fileNumber(m[1])} ${kanjiRanks.indexOf(m[2]) + 1}`
          : reg === engineSquare
            ? `${m[1]} ${m[2].toUpperCase()}`
            : `${hexNumber(m[1])} ${hexNumber(m[2])}`,
        m[0].length,
      ];
  }
  return;
}

// P-76, G79-78, +B-55, Ln-2b
// P-7f, G7i-7h, 7g7f
// 歩-76, 金(79)-78
// ７六歩, ５八金左上, ５三成香, ４五角打(KIF), 丑二角ナル
export function renderMoveOrDrop(
  md: string,
  variant: VariantKey = 'standard',
  engine = false,
): string {
  const words: Record<string, string> = {
    ...symbols,
    ...kanjiRoles,
    ...westernRoles(variant),
    ...(variant === 'kyotoshogi' ? { と: 'tokin' } : {}),
  };
  const keys = Object.keys(words).sort((a, b) => b.length - a.length);
  const res: string[] = [];
  let i = 0;
  while (i < md.length) {
    const square = matchSquare(md, i, engine);
    if (square) {
      res.push(square[0]);
      i += square[1];
      continue;
    }
    const key = keys.find(k => md.startsWith(k, i));
    if (key) {
      // a leading + is part of the piece: +B-55
      res.push(i === 0 && key === '+' ? 'promoted' : words[key]);
      i += key.length;
      continue;
    }
    const c = md[i];
    if (Number.parseInt(c)) res.push(c);
    else if (c >= 'a' && c <= 'l') res.push(c.toUpperCase());
    i++;
  }
  return res.filter(s => s.length).join(' ');
}
