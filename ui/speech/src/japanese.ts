// short and full kanji of Japanese and KIF notations
const pieces: Record<string, string> = {
  歩: 'ふ',
  歩兵: 'ふ',
  香: 'きょう',
  香車: 'きょう',
  桂: 'けい',
  桂馬: 'けい',
  銀: 'ぎん',
  銀将: 'ぎん',
  金: 'きん',
  金将: 'きん',
  角: 'かく',
  角行: 'かく',
  飛: 'ひ',
  飛車: 'ひ',
  と: 'と',
  と金: 'と',
  成香: 'なりきょう',
  成桂: 'なりけい',
  成銀: 'なりぎん',
  馬: 'うま',
  龍馬: 'うま',
  龍: 'りゅう',
  龍王: 'りゅう',
  玉: 'おう',
  王: 'おう',
  玉将: 'おう',
  // chushogi, read by the full name
  豹: 'もうひょう',
  猛豹: 'もうひょう',
  銅: 'どうしょう',
  銅将: 'どうしょう',
  象: 'すいぞう',
  醉象: 'すいぞう',
  反: 'へんしゃ',
  反車: 'へんしゃ',
  虎: 'もうこ',
  盲虎: 'もうこ',
  麒: 'きりん',
  麒麟: 'きりん',
  鳳: 'ほうおう',
  鳳凰: 'ほうおう',
  横: 'おうぎょう',
  横行: 'おうぎょう',
  竪: 'じゅぎょう',
  竪行: 'じゅぎょう',
  獅: 'しし',
  獅子: 'しし',
  奔: 'ほんおう',
  奔王: 'ほんおう',
  仲: 'ちゅうにん',
  仲人: 'ちゅうにん',
  駒: 'はっく',
  白駒: 'はっく',
  小角: 'しょうかく',
  金飛車: 'きんびしゃ',
  太: 'たいし',
  太子: 'たいし',
  鯨: 'げいげい',
  鯨鯢: 'げいげい',
  鹿: 'ひろく',
  飛鹿: 'ひろく',
  猪: 'ほんちょ',
  奔猪: 'ほんちょ',
  牛: 'ひぎゅう',
  飛牛: 'ひぎゅう',
  鷹: 'かくおう',
  角鷹: 'かくおう',
  鷲: 'ひじゅ',
  飛鷲: 'ひじゅ',
  // dobutsu
  ひよこ: 'ひよこ',
  ぞう: 'ぞう',
  きりん: 'きりん',
  にわとり: 'にわとり',
  ライオン: 'ライオン',
};

const words: Record<string, string> = {
  成: 'なり',
  ナル: 'なり',
  不成: 'ならず',
  打: 'うつ',
  直: 'すぐ',
  寄: 'よる',
  引: 'ひく',
  上: 'あがる',
  行: 'ゆく',
  下: 'さがる',
  右: 'みぎ',
  左: 'ひだり',
  中: 'なか',
  跳: 'とぶ',
  同: 'どう',
  '同　': 'どう',
  仝: 'どう',
  居喰い: 'いぐい',
  居食い: 'いぐい',
  じっと: 'じっと',
};

const zodiac = '子丑寅卯辰巳午未申酉戌亥';
// ７六, 1２十一 (chushogi KIF), 辰八 (yorozuya)
const square = `(?:[1-9１-９][0-9０-９]?|[${zodiac}])(?:十[一二]?|[一二三四五六七八九])`;
const pieceReg = Object.keys(pieces)
  .sort((a, b) => b.length - a.length)
  .join('|');
const jReg = new RegExp(
  [
    `(?:(${square})・)?`, // chushogi lion: first step
    `(${square}|同　?|仝)`, // destination
    '(?:',
    `(${pieceReg})`,
    '([打左右上行引寄直中跳下]*)', // every modifier
    '(成|不成|ナル)?',
    '(?:（(居食い)）|\\((じっと)\\))?', // chushogi KIF
    `(?:\\((\\d\\d)\\)| （←(${square})）)?`, // KIF origin
    '|(居喰い))', // chushogi igui
    '|(じっと)', // chushogi jitto
  ].join(''),
  'g',
);

// full-width file and kanji rank: ５八, 1２十一
function readSquare(sq: string | undefined): string | undefined {
  if (!sq) return;
  const zodiacIndex = zodiac.indexOf(sq[0]);
  return (zodiacIndex >= 0 ? `${zodiacIndex + 1}${sq.slice(1)}` : sq).replace(/[0-9]/g, c =>
    String.fromCharCode(c.charCodeAt(0) + 0xfee0),
  );
}

// ７六歩(77) -> ７七
function readNumberSquare(sq: string | undefined): string | undefined {
  if (!sq) return;
  return readSquare(sq[0] + '一二三四五六七八九'[Number.parseInt(sq[1]) - 1]);
}

// ７六歩, ５八金左上, 同　銀, ４五角打(KIF), 丑二角ナル (yorozuya), ５八・５七獅 (chushogi)
export function renderMoveOrDrop(md: string): string | undefined {
  const res: (string | undefined)[] = [];
  for (const m of md.matchAll(jReg)) {
    const [, mid, dest, piece, mods, prom, kifIgui, kifJitto, origin, kifOrigin, igui, jitto] = m;
    const from = readNumberSquare(origin) || readSquare(kifOrigin);
    res.push(
      readSquare(mid),
      words[dest] || readSquare(dest),
      piece && pieces[piece],
      ...(mods || '').split('').map(c => words[c]),
      prom && words[prom],
      words[kifIgui || kifJitto || igui || jitto],
      from && `${from}から`,
    );
  }
  const text = res.filter(s => s?.length).join(' ');
  return text || undefined;
}
