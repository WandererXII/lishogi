import throttle from 'common/throttle';
import type SimulCtrl from './ctrl';

// when the simul no longer exists
const onFail = () => window.lishogi.reload();

const post = (action: string) => (id: string) =>
  window.lishogi.xhr.json('POST', `/simul/${id}/${action}`).catch(onFail);

// an account restriction (bot, engine, booster): let the browser show the server's explanation
const join = (id: string, variant: VariantKey) => {
  const url = `/simul/${id}/join/${variant}`;
  return window.lishogi.xhr.json('POST', url).catch(res => {
    if (res?.status !== 403) return onFail();
    const form = document.createElement('form');
    form.method = 'post';
    form.action = url;
    document.body.appendChild(form);
    form.submit();
  });
};

const xhr: Record<
  'ping' | 'start' | 'abort' | 'join' | 'withdraw' | 'accept' | 'reject',
  (...args: any[]) => any
> = {
  ping: post('host-ping'),
  start: post('start'),
  abort: post('abort'),
  join: throttle(3500, (ctrl: SimulCtrl, variant: VariantKey) =>
    join(ctrl.data.id, variant).then(() => ctrl.clear()),
  ),
  withdraw: (ctrl: SimulCtrl) => post('withdraw')(ctrl.data.id).then(() => ctrl.clear()),
  accept: (user: string) => post(`accept/${user}`),
  reject: (user: string) => post(`reject/${user}`),
};

export default xhr;
