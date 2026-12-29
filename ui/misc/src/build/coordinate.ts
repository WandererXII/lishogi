import { prefs } from 'common/prefs';
import { capitalize } from 'common/string';
import { colorName } from 'shogi/color-name';
import { COLORS } from 'shogiops/constants';
import { handRoles } from 'shogiops/position/util';

interface CoordinatesOpts {
  scoreUrl: string | null;
}

type ColorPref = Color | 'random';

const duration: number = 30 * 1000;
const tickDelay: number = 50;

function main(opts: CoordinatesOpts): void {
  const trainer = document.getElementById('trainer')!;
  const find = (selector: string) => trainer.querySelector<HTMLElement>(selector)!;
  const board = find('.coord-trainer__board .sg-wrap');
  const side = find('.coord-trainer__side');
  const currentColor = find('.coord-trainer__button .current-color');
  const bar = find('.progress_bar');
  const coords = [find('#next_coord0'), find('#next_coord1')];
  const start = find('.coord-trainer__button .start');
  const explanation = find('.coord-trainer__table .explanation');
  const scoreEl = find('.coord-trainer__score');
  const timer = find('.coord-trainer__timer');

  const scoreUrl = opts.scoreUrl;
  const notationPref = Number.parseInt(document.body.dataset.notation || '0');
  const colorStorage = window.lishogi.storage.make('coordinate.color2');

  let ground: ReturnType<typeof window.Shogiground>;

  let color: Color;
  let startAt: Date;
  let score: number;
  let wrongTimeout: Timeout;

  board.classList.remove('preload');
  const showColor = () => {
    const colorPref = colorStorage.get() || 'random';
    const colorWithFallback: ColorPref = (COLORS as readonly string[]).includes(colorPref)
      ? (colorPref as Color)
      : 'random';

    color = colorWithFallback === 'random' ? COLORS[Math.round(Math.random())] : colorWithFallback;
    if (!ground)
      ground = window.Shogiground(
        {
          activeColor: undefined,
          hands: {
            roles: handRoles('standard'),
            inlined: true,
          },
          coordinates: { enabled: false },
          blockTouchScroll: true,
          drawable: { enabled: false },
          movable: {
            free: false,
          },
          highlight: {
            hovered: true,
          },
          orientation: color,
        },
        {
          board: board,
        },
      );
    else if (color !== ground.state.orientation) ground.toggleOrientation();
    trainer.classList.remove('sente', 'gote');
    trainer.classList.add(color);
    currentColor.textContent = capitalize(colorName(color, false));
  };
  showColor();

  const colorPrefs: ColorPref[] = ['sente', 'random', 'gote'];
  const storedColor = colorPrefs.indexOf(colorStorage.get() as ColorPref);
  const checkedColor = storedColor === -1 ? colorPrefs.indexOf('random') : storedColor;
  trainer.querySelectorAll<HTMLInputElement>('form.color input').forEach(input => {
    input.checked = input.value === `${checkedColor}`;
    input.addEventListener('change', () => {
      colorStorage.set(colorPrefs[Number.parseInt(input.value)]);
      showColor();
    });
  });

  // the canvases get replaced after each game, so the old charts must be destroyed
  let charts: { destroy(): void }[] = [];
  const showCharts = () => {
    charts.forEach(c => {
      c.destroy();
    });
    charts = [];
    side.querySelectorAll<HTMLCanvasElement>('.user_chart').forEach(canvas => {
      const data: number[] = JSON.parse(canvas.dataset.points || '[]');
      if (data.length < 2) canvas.remove();
      else charts.push((window.lishogi.modules as any).chartCoordinate(canvas, data));
    });
  };
  showCharts();

  const clearCoords = () => {
    coords.forEach(el => {
      el.textContent = '';
      delete el.dataset.key;
    });
  };

  // raw coordinate key, e.g. '55' (file + rank digits)
  const newCoord = (prevCoord: string | undefined): string => {
    // disallow the previous coordinate's row or file from being selected
    const files = '123456789'.replace(prevCoord?.[0] ?? '', '');
    const rows = '123456789'.replace(prevCoord?.[1] ?? '', '');

    return (
      files[Math.floor(Math.random() * files.length)] +
      rows[Math.floor(Math.random() * rows.length)]
    );
  };

  const setCoord = (el: HTMLElement, key: string) => {
    el.dataset.key = key;
    el.textContent = codeCoords(key);
  };

  const advanceCoords = () => {
    const lastElement = coords.shift()!;
    coords.forEach((el, i) => {
      el.id = `next_coord${i}`;
    });
    lastElement.id = `next_coord${coords.length}`;
    setCoord(lastElement, newCoord(coords[coords.length - 1].dataset.key));
    coords.push(lastElement);
  };

  const stop = () => {
    clearCoords();
    trainer.classList.remove('play', 'wrong');
    currentColor.textContent = '';
    ground.set({
      events: {
        select: undefined,
      },
    });
    if (scoreUrl)
      window.lishogi.xhr
        .text('POST', scoreUrl, {
          formData: {
            color: color,
            score: score,
          },
        })
        .then(html => {
          const scores = side.querySelector('.scores');
          if (scores) scores.innerHTML = html;
          showCharts();
        });
  };

  const tick = () => {
    const spent = Math.min(duration, Date.now() - startAt.getTime());
    const left = ((duration - spent) / 1000).toFixed(1);
    if (+left < 10) {
      timer.classList.add('hurry');
    }
    timer.textContent = left;
    bar.style.width = `${(100 * spent) / duration}%`;
    if (spent < duration) setTimeout(tick, tickDelay);
    else stop();
  };

  function codeCoords(key: string) {
    const rankMap1: Record<string, string> = {
      1: '一',
      2: '二',
      3: '三',
      4: '四',
      5: '五',
      6: '六',
      7: '七',
      8: '八',
      9: '九',
    };
    const rankMap2: Record<string, string> = {
      1: 'a',
      2: 'b',
      3: 'c',
      4: 'd',
      5: 'e',
      6: 'f',
      7: 'g',
      8: 'h',
      9: 'i',
    };
    const rankMap3: Record<string, string> = {
      1: '子',
      2: '丑',
      3: '寅',
      4: '卯',
      5: '辰',
      6: '巳',
      7: '午',
      8: '未',
      9: '申',
    };
    switch (notationPref) {
      // 11
      case prefs.notation.WESTERN:
      case prefs.notation.KAWASAKI:
        return key;
      // 1一
      case prefs.notation.JAPANESE:
      case prefs.notation.KIF:
        return key[0] + rankMap1[key[1]];
      case prefs.notation.YOROZUYA:
        return rankMap3[key[0]] + rankMap1[key[1]];
      default:
        return key[0] + rankMap2[key[1]];
    }
  }

  start.addEventListener('click', () => {
    explanation.remove();
    trainer.classList.add('play');
    trainer.classList.remove('init');
    timer.classList.remove('hurry');
    showColor();
    clearCoords();
    score = 0;
    scoreEl.textContent = `${score}`;
    bar.style.width = '0';
    setTimeout(() => {
      startAt = new Date();
      ground.set({
        events: {
          select: (key: string) => {
            const hit = key[0] + (key.charCodeAt(1) - 96).toString() === coords[0].dataset.key;
            if (hit) {
              score++;
              scoreEl.textContent = `${score}`;
              advanceCoords();
            } else {
              clearTimeout(wrongTimeout);
              trainer.classList.add('wrong');

              wrongTimeout = setTimeout(() => {
                trainer.classList.remove('wrong');
              }, 500);
            }
          },
        },
      });
      setCoord(coords[0], newCoord(undefined));
      for (let i = 1; i < coords.length; i++)
        setCoord(coords[i], newCoord(coords[i - 1].dataset.key));
      tick();
    }, 1000);
  });
}

window.lishogi.registerModule(__bundlename__, main);
