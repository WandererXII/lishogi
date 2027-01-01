import type { MaybeVNodes } from 'common/snabbdom';
import type { VNode } from 'snabbdom';
import type TournamentController from '../../ctrl';
import * as pagination from '../../pagination';
import { teamStanding } from '../arena/battle';
import { arenaControls } from '../arena/controls';
import { arenaStanding } from '../arena/standing';
import { organizedStanding } from '../arrangement/organized/standing';
import { robinTable } from '../arrangement/robin/table';
import header from '../header';
import type { ViewHandler } from '../main';
import { proverbWrap } from '../util';

const name = 'created';

function main(ctrl: TournamentController): MaybeVNodes {
  const pag = pagination.players(ctrl);
  if (ctrl.isArena())
    return [
      header(ctrl),
      teamStanding(ctrl),
      arenaControls(ctrl, pag),
      arenaStanding(ctrl, pag),
      proverbWrap(ctrl),
    ];
  else if (ctrl.isRobin()) return [header(ctrl), robinTable(ctrl)];
  else return [header(ctrl), organizedStanding(ctrl)];
}

function table(_ctrl: TournamentController): VNode | undefined {
  return undefined;
}

export const created: ViewHandler = {
  name,
  main,
  table,
};
