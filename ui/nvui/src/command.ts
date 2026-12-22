import { i18n } from 'i18n';
import type { Hands, Pieces } from 'shogiground/types';
import { dimensions } from 'shogiops/position/util';
import { renderPieceKeys, renderPiecesOn, type Style } from './shogi';

export const commands = {
  piece: {
    help: () => `p: ${i18n('nvui:readPieceLocations')}`,
    apply(c: string, pieces: Pieces, hands: Hands, style: Style): string | undefined {
      return tryC(c, /^p (p|l|n|s|g|b|r|k|\+p|\+l|\+n|\+s|\+b|\+r|d|h|t)$/i, p =>
        renderPieceKeys(pieces, hands, p, style),
      );
    },
  },
  scan: {
    help: () => `s: ${i18n('nvui:readRankOrFile')}`,
    apply(c: string, pieces: Pieces, style: Style, variant: VariantKey): string | undefined {
      const dims = dimensions(variant);
      return tryC(c, /^s(?:can)? ([1-9][a-i]?|[a-i])$/i, p => {
        const q = p.toLowerCase();
        const file = q.match(/[1-9]/)?.[0];
        const rank = q.match(/[a-i]/)?.[0];
        if ((file && Number(file) > dims.files) || (rank && rank.charCodeAt(0) - 97 >= dims.ranks))
          return undefined;
        return renderPiecesOn(pieces, q, style);
      });
    },
  },
};

function tryC<A>(c: string, regex: RegExp, f: (arg: string) => A | undefined): A | undefined {
  if (!c.match(regex)) return undefined;
  return f(c.replace(regex, '$1'));
}
