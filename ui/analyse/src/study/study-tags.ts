import { onInsert } from 'common/snabbdom';
import { i18n, i18nFormatCapitalized } from 'i18n';
import { colorName } from 'shogi/color-name';
import { isHandicap } from 'shogiops/handicaps';
import { h, thunk, type VNode } from 'snabbdom';
import type AnalyseCtrl from '../ctrl';
import { tagToKif } from '../notation-export';
import type { StudyChapter, StudyCtrl, StudyTagsCtrl, TagTypes } from './interfaces';

const unwantedTags = ['Result', 'SenteElo', 'SenteTitle', 'GoteElo', 'GoteTitle'];

function editable(value: string, submit: (v: string) => void): VNode {
  return h('input', {
    key: value, // force to redraw on change, to visibly update the input value
    attrs: {
      spellcheck: false,
      placeholder: '-',
      value,
    },
    hook: onInsert<HTMLInputElement>(el => {
      el.onblur = () => {
        el.value = el.value.trim();
        if (el.value !== value) submit(el.value);
      };
      el.onkeydown = e => {
        if (e.key === 'Enter' && !e.isComposing) el.blur();
      };
    }),
  });
}

function fixed(text: string) {
  return h('span', text);
}

function renderTags(
  chapter: StudyChapter,
  submit: StudyTagsCtrl['submit'] | false,
  types: TagTypes,
): VNode {
  const values = new Map(chapter.tags);
  const names = submit ? [...new Set([...types, ...values.keys()])] : [...values.keys()];
  const handicap = isHandicap({ rules: chapter.setup.variant.key, sfen: chapter.initialSfen });

  return h(
    'table.slist',
    h(
      'tbody',
      names
        .filter(name => !unwantedTags.includes(name))
        .map(name => {
          const value = values.get(name) || '';
          return h('tr', { key: name }, [
            h(
              'th',
              { attrs: { title: tagToKif(name, handicap) || '' } },
              translateTag(name, handicap),
            ),
            h('td', submit ? editable(value, submit(chapter.id, name)) : fixed(value)),
          ]);
        }),
    ),
  );
}

export function ctrl(
  root: AnalyseCtrl,
  getChapter: () => StudyChapter,
  types: TagTypes,
): StudyTagsCtrl {
  return {
    submit(chapterId, name) {
      return value =>
        root.study!.makeChange('setTag', { chapterId, name, value: value.slice(0, 140) });
    },
    getChapter,
    types,
  };
}
function doRender(root: StudyCtrl): VNode {
  return h(
    'div',
    renderTags(root.tags.getChapter(), root.vm.mode.write && root.tags.submit, root.tags.types),
  );
}

function translateTag(tag: string, handicap: boolean): string {
  const transformString = (str: string) => `${str[0].toLowerCase()}${str.slice(1)}`;
  if (tag === 'Sente' || tag === 'Gote') {
    return colorName(tag.toLowerCase() as Color, handicap);
  } else if (tag.startsWith('Sente') || tag.startsWith('Gote')) {
    return i18nColorTag(tag, handicap);
  } else return tagI18n[`${transformString(tag)}Tag`] || tag;
}

export function view(root: StudyCtrl): VNode {
  const chapter = root.tags.getChapter();
  const tagKey = chapter.tags
    .filter((t: any) => !unwantedTags.includes(t[0]))
    .map((t: any) => t.join(':'))
    .join(',');
  const key =
    chapter.id + root.data.name + chapter.name + root.data.likes + tagKey + root.vm.mode.write;
  return thunk(`div.${chapter.id}`, doRender, [root, key]);
}

function i18nColorTag(tag: string, handicap: boolean): string {
  const xTag = `${tag.replace(/^(Sente|Gote)/, 'x')}Tag`;
  const color = tag.startsWith('Sente') ? 'sente' : 'gote';
  switch (xTag) {
    case 'xTeamTag':
      return i18nFormatCapitalized('study:xTeamTag', colorName(color, handicap));
    default:
      return tagI18n[tag] || tag;
  }
}

const tagI18n: Record<string, string> = {
  startTag: i18n('study:startTag'),
  endTag: i18n('study:endTag'),
  siteTag: i18n('study:siteTag'),
  eventTag: i18n('study:eventTag'),
  timeControlTag: i18n('study:timeControlTag'),
  openingTag: i18n('study:openingTag'),
  problemNameTag: i18n('study:problemNameTag'),
  problemIdTag: i18n('study:problemIdTag'),
  dateOfPublicationTag: i18n('study:dateOfPublicationTag'),
  composerTag: i18n('study:composerTag'),
  publicationTag: i18n('study:publicationTag'),
  collectionTag: i18n('study:collectionTag'),
  lengthTag: i18n('study:lengthTag'),
  prizeTag: i18n('study:prizeTag'),
};
