import { attributesModule, classModule, eventListenersModule, init, type VNode } from 'snabbdom';

const sInit: (oldVnode: VNode | Element, vnode: VNode) => VNode = init([
  classModule,
  attributesModule,
  eventListenersModule,
]);

export default sInit;
