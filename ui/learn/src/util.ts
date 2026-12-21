import type { Position } from 'shogiops/position/position';
import { forsythToPiece, parseSfen } from 'shogiops/sfen';
import type { Piece } from 'shogiops/types';
import { opposite, parseSquareName, parseUsi } from 'shogiops/util';
import type { VNodeData } from 'snabbdom';
import type LearnCtrl from './ctrl';
import type { Level, Scenario, UsiWithColor } from './interfaces';

export function createScenario(usis: Usi[], color: Color = 'sente', switchColor = false): Scenario {
  return usis.map((usi, i) => {
    return {
      usi: usi,
      color: switchColor && i % 2 ? opposite(color) : color,
    };
  });
}

export function currentPosition(level: Level, usiCList: UsiWithColor[] = []): Position {
  let shogi = parseSfen('standard', level.sfen, false).unwrap();
  const obstacles = level.obstacles;

  if (obstacles)
    for (const obstacle of obstacles) {
      shogi = shogi.update({
        board: shogi.board.withPieceAt(parseSquareName(obstacle), {
          role: 'pawn',
          color: opposite(level.color),
        }),
      });
    }

  for (const uc of usiCList) {
    shogi = shogi.update({ turn: uc.color });
    shogi = shogi.play(parseUsi(uc.usi)!);
  }
  return shogi;
}

export function toPiece(sfenPiece: string): Piece {
  return forsythToPiece('standard')(sfenPiece)!;
}

export function average(nums: number[]): number {
  const sum = nums.reduce((a, b) => a + b, 0);
  return sum / nums.length || 0;
}

// a clickable element that is not a link or a button: reachable with Tab, activated with Enter or Space
export function keyboardClick(f: (e: Event) => void): VNodeData {
  return {
    attrs: { role: 'button', tabindex: 0 },
    on: {
      click: f,
      keydown: (e: KeyboardEvent) => {
        if (e.key === 'Enter' || e.key === ' ') {
          e.preventDefault();
          f(e);
        }
      },
    },
  };
}

// stage dialogs: Tab and Shift+Tab cycle through the dialog's actions instead of the page behind it
export function trapFocus(e: KeyboardEvent): void {
  if (e.key !== 'Tab') return;
  const items = Array.from(
    (e.currentTarget as HTMLElement).querySelectorAll<HTMLElement>(
      'button, [href], [tabindex]:not([tabindex="-1"])',
    ),
  );
  const first = items[0];
  const last = items[items.length - 1];
  if (!first) return;
  if (e.shiftKey ? document.activeElement === first : document.activeElement === last) {
    e.preventDefault();
    (e.shiftKey ? last : first).focus();
  }
}

// keyboard focus lands on the map tile of the stage just left (or the first tile)
export function backToMenu(ctrl: LearnCtrl): void {
  const href = `/learn#/${ctrl.vm?.stage.id}`;
  ctrl.setHome();
  ctrl.redraw();
  const tiles = Array.from(document.querySelectorAll<HTMLElement>('.learn-stages a.stage'));
  (tiles.find(a => a.getAttribute('href') === href) || tiles[0])?.focus();
}
