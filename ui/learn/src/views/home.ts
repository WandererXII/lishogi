import { icons } from 'common/icons';
import { i18n, i18nFormat } from 'i18n';
import { h, type VNode } from 'snabbdom';
import { categories } from '../categories';
import type LearnCtrl from '../ctrl';
import { focusBoard } from '../ground';
import type { Stage } from '../interfaces';
import { other, samuraiHelmet, stages } from '../svg';
import { average, keyboardClick } from '../util';

function calcStars(ctrl: LearnCtrl): { total: number; max: number } {
  const max = ctrl.stages.map(s => s.levels.length).reduce((a, b) => a + b, 0) * 3;
  const total: number = ctrl.stages
    .map(s => ctrl.progress.get(s.key).reduce((a, b) => a + b, 0))
    .reduce((a, b) => a + b, 0);
  return { total, max };
}

// 0% and 100% only for no and all stars
function calcPercentage(total: number, max: number): number {
  if (total <= 0) return 0;
  if (total >= max) return 100;
  return Math.min(99, Math.max(1, Math.round((total / max) * 100)));
}

function makeStars(start: number) {
  const stars = [];
  for (let i = 0; i < start; i++)
    stars.push(
      h('i', {
        attrs: {
          'data-icon': icons.starFull,
        },
      }),
    );
  return stars;
}

function ribbon(s: Stage, status: string, res: number[]) {
  if (status === 'future') return;
  let content: VNode[] | string;
  if (status === 'ongoing') {
    content = res.length > 0 ? [res.length, s.levels.length].join(' / ') : i18n('learn:play');
  } else content = makeStars(Math.floor(average(res)));
  return h(`div.ribbon.${status}`, h('div.ribbon-inner', content));
}

function side(ctrl: LearnCtrl) {
  const { total, max } = calcStars(ctrl);
  const progress = calcPercentage(total, max);
  return h(`div.learn__side-home${total >= max ? '.done' : ''}`, [
    h('div.fat', {
      props: {
        innerHTML: samuraiHelmet,
      },
    }),
    h('h1', i18n('learn:learnShogi')),
    h('h2', i18n('learn:byPlaying')),
    h('div.progress', [
      h('div.text', i18nFormat('learn:progressX', `${progress}%`)),
      h('div.bar', {
        style: {
          width: `${progress}%`,
        },
      }),
    ]),
    h('div.actions', [
      total > 0
        ? h(
            'a.confirm',
            keyboardClick(() => {
              if (confirm(i18n('learn:youWillLoseAllYourProgress'))) ctrl.reset();
            }),
            i18n('learn:resetMyProgress'),
          )
        : null,
    ]),
  ]);
}

function whatNext(ctrl: LearnCtrl) {
  const makeStage = (
    href: string,
    svg: string,
    title: string,
    subtitle: string,
    done?: boolean,
  ) => {
    return h(
      `a.stage${done ? '.done' : ''}`,
      {
        attrs: {
          href: href,
        },
      },
      [
        done ? h('div.ribbon.done', h('div.ribbon-inner', makeStars(3))) : null,
        h('div.stage-img', {
          props: {
            innerHTML: svg,
          },
        }),
        h('div.text', [h('h3', title), h('p.subtitle', subtitle)]),
      ],
    );
  };
  const userId = ctrl.progress.progress._id;
  return h('div.categ.what_next', [
    h('h2', i18n('learn:whatNext')),
    h('p', i18n('learn:youKnowHowToPlayShogi')),
    h('div.categ_stages', [
      userId
        ? makeStage(
            `/@/${userId}`,
            other.beamsAura,
            i18n('learn:register'),
            i18n('learn:getAFreeLishogiAccount'),
            true,
          )
        : makeStage(
            '/signup',
            other.beamsAura,
            i18n('learn:register'),
            i18n('learn:getAFreeLishogiAccount'),
          ),
      makeStage(
        '/friendly-sites',
        stages.king,
        i18n('learn:shogiResources'),
        i18n('learn:curatedShogiResources'),
      ),
      makeStage(
        '/training',
        other.bullseye,
        i18n('puzzles'),
        i18n('learn:exerciseYourTacticalSkills'),
      ),
      makeStage(
        '/#hook',
        other.swordClash,
        i18n('learn:playPeople'),
        i18n('learn:opponentsFromAroundTheWorld'),
      ),
      makeStage(
        '/#ai',
        other.vintageRobot,
        i18n('learn:playMachine'),
        i18n('learn:testYourSkillsWithTheComputer'),
      ),
    ]),
  ]);
}

function titleVerbosityClass(title: string) {
  return title.length > 18 ? '.vvv' : '';
}

export default function (ctrl: LearnCtrl): VNode {
  let prevComplete = true;
  return h('div.main.learn.learn--map', [
    h('div.learn__side', side(ctrl)),
    h('div.learn__main.learn-stages', [
      ...categories.map(categ => {
        return h('div.categ', [
          h('h2', categ.name),
          h(
            'div.categ_stages',
            categ.stages.map(s => {
              const res = ctrl.progress.get(s.key).filter(s => s > 0);

              const complete = res.length === s.levels.length;
              let status = 'future';
              if (complete) {
                status = 'done';
              } else if (prevComplete || res.length > 0) {
                status = 'ongoing';
                prevComplete = false;
              }
              return h(
                `a.stage.${status}${
                  s.id === 1 && !ctrl.stages.some(st => ctrl.progress.has(st.key)) ? '.first' : ''
                }`,
                {
                  attrs: { href: `/learn#/${s.id}` },
                  on: {
                    click: e => {
                      e.preventDefault();
                      ctrl.setLesson(s.id);
                      ctrl.redraw();
                      focusBoard(ctrl);
                    },
                  },
                },
                [
                  ribbon(s, status, res),
                  h('div.stage-img', {
                    props: {
                      innerHTML: stages[s.key],
                    },
                  }),
                  h(`div.text${titleVerbosityClass(s.title)}`, [
                    h('h3', s.title),
                    h('p.subtitle', s.subtitle),
                  ]),
                ],
              );
            }),
          ),
        ]);
      }),
      whatNext(ctrl),
    ]),
  ]);
}
