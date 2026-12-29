import { capitalize } from 'common/string';
import { i18n, i18nFormat, i18nFormatCapitalized, i18nVdomPlural } from 'i18n';
import { colorName } from 'shogi/color-name';

export function separateTimestamp(str: string): [string, string] {
  const match = str.match(/\[(.*?)\]/);
  return match ? [match[1], str.replace(/^\[.*?\]\s?/, '')] : ['', str];
}

export function translateMessage(t: string): string {
  const parts = t.split(':');
  const prefix = parts[0];

  if (prefix !== 'key') return t;

  const trans = parts[1];
  // lowercase: lines stored before the fix contain 'Sente'/'Gote'
  const color = parts[2]?.toLowerCase() as Color;
  const handicap = parts[3] === 'true';

  switch (trans) {
    case 'takebackPropositionAccepted':
      return i18n('takebackPropositionAccepted');
    case 'takebackPropositionSent':
      return i18n('takebackPropositionSent');
    case 'takebackPropositionCanceled':
      return i18n('takebackPropositionCanceled');
    case 'takebackPropositionDeclined':
      return i18n('takebackPropositionDeclined');
    case 'rematchOfferAccepted':
      return i18n('rematchOfferAccepted');
    case 'rematchOfferCanceled':
      return i18n('rematchOfferCanceled');
    case 'rematchOfferDeclined':
      return i18n('rematchOfferDeclined');
    case 'rematchOfferSent':
      return i18n('rematchOfferSent');
    case 'drawOfferAccepted':
      return i18n('drawOfferAccepted');
    case 'xOffersDraw':
      return i18nFormatCapitalized('xOffersDraw', colorName(color, handicap));
    case 'drawOfferCanceled':
      return i18n('drawOfferCanceled');
    case 'xDeclinesDraw':
      return i18nFormatCapitalized('xDeclinesDraw', colorName(color, handicap));
    case 'adjournmentOfferAccepted':
      return i18n('adjournmentOfferAccepted');
    case 'xOffersAdjournment':
      return i18nFormatCapitalized('xOffersAdjournment', colorName(color, handicap));
    case 'adjournmentOfferCanceled':
      return i18n('adjournmentOfferCanceled');
    case 'xDeclinesAdjournment':
      return i18nFormatCapitalized('xDeclinesAdjournment', colorName(color, handicap));
    case 'adjournmentOfferSent':
      return i18n('adjournmentOfferSent');
    case 'gameResumed':
      return i18n('gameResumed');
    case 'xOffersResumption':
      return i18nFormatCapitalized('xOffersResumption', colorName(color, handicap));
    case 'resumptionOfferCanceled':
      return i18n('resumptionOfferCanceled');
    case 'xDeclinesResumption':
      return i18nFormatCapitalized('xDeclinesResumption', colorName(color, handicap));
    case 'gameAborted':
      return i18n('gameAborted');
    case 'xGetsMoreTime':
      return i18nFormatCapitalized('xGetsMoreTime', colorName(color, handicap));
    case 'xGetsNbMoreSeconds': {
      // parts[4]: number of seconds
      const seconds = Number.parseInt(parts[4]);
      return Number.isNaN(seconds)
        ? i18nFormatCapitalized('xGetsMoreTime', colorName(color, handicap))
        : capitalize(
            i18nVdomPlural('xGetsNbMoreSeconds', seconds, colorName(color, handicap), seconds).join(
              '',
            ),
          );
    }
    case 'lishogiHasBeenUpdated':
      return i18n('lishogiHasBeenUpdated');
    case 'xPlayedIllegalMove':
      return i18nFormat('xPlayedIllegalMove', colorName(color, handicap));
    // playban warnings: parts[2] is the username
    case 'playbanWarningAbort':
      return i18nFormat('playbanWarningAbort', parts[2]);
    case 'playbanWarningNoStart':
      return i18nFormat('playbanWarningNoStart', parts[2]);
    case 'playbanWarningRageQuit':
      return i18nFormat('playbanWarningRageQuit', parts[2]);
    case 'playbanWarningSitting':
      return i18nFormat('playbanWarningSitting', parts[2]);
    case 'playbanWarningSandbag':
      return i18nFormat('playbanWarningSandbag', parts[2]);
    default:
      console.warn('Unhandled translation', t);
      return i18n(trans as any);
  }
}
