import { h, type VNode } from 'snabbdom';

export function formButton(name: string, disabled = false): VNode {
  return h(
    'div.form-actions.full',
    h(
      'button.button',
      {
        class: { disabled },
        attrs: { type: 'submit', disabled },
      },
      name,
    ),
  );
}
