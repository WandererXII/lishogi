/* Based on: */
/*!
 * hoverIntent v1.10.0 // 2019.02.25 // jQuery v1.7.0+
 * http://briancherne.github.io/jquery-hoverIntent/
 *
 * You may use hoverIntent under the terms of the MIT license. Basically that
 * means you are free to use hoverIntent as long as this header is left intact.
 * Copyright 2007-2019 Brian Cherne
 */

import { hasTouchEvents } from './mobile';

type State = any;

const menuSlowdown = (): void => {
  if (hasTouchEvents) return;

  const interval = 100;
  const sensitivity = 10;
  const timeoutKey = 'timeoutId';

  // current X and Y position of mouse, updated during mousemove tracking (shared across instances)
  let cX: number;
  let cY: number;

  // saves the current pointer position coordinates based on the given mousemove event
  const track = (ev: MouseEvent) => {
    cX = ev.pageX;
    cY = ev.pageY;
  };

  // state properties:
  // timeoutId = timeout ID, reused for tracking mouse position and delaying "out" handler
  // isActive = plugin state, true after `over` is called just until `out` is called
  // pX, pY = previously-measured pointer coordinates, updated at each polling interval
  let state: State = {};

  document.querySelectorAll<HTMLElement>('#topnav.hover').forEach(el => {
    el.classList.remove('hover');
    const handler = () => el.classList.toggle('hover');

    // compares current and previous mouse positions
    const compare = () => {
      // compare mouse positions to see if pointer has slowed enough to trigger `over` function
      if (
        Math.sqrt((state.pX - cX) * (state.pX - cX) + (state.pY - cY) * (state.pY - cY)) <
        sensitivity
      ) {
        el.removeEventListener('mousemove', track);
        delete state[timeoutKey];
        // set hoverIntent state as active for this element (permits `out` handler to trigger)
        state.isActive = true;
        handler();
      } else {
        // set previous coordinates for next comparison
        state.pX = cX;
        state.pY = cY;
        // use self-calling timeout, guarantees intervals are spaced out properly (avoids JavaScript timer bugs)
        state[timeoutKey] = setTimeout(compare, interval);
      }
    };

    // A private function for handling mouse 'hovering'
    const handleHover = (ev: MouseEvent) => {
      // clear any existing timeout
      if (state[timeoutKey]) state[timeoutKey] = clearTimeout(state[timeoutKey]);

      // handle the event, based on its type
      if (ev.type == 'mouseenter') {
        // do nothing if already active or a button is pressed (dragging a piece)
        if (state.isActive || ev.buttons) return;
        // set "previous" X and Y position based on initial entry point
        state.pX = ev.pageX;
        state.pY = ev.pageY;
        // update "current" X and Y position based on mousemove
        el.addEventListener('mousemove', track);
        // start polling interval (self-calling timeout) to compare mouse coordinates over time
        state[timeoutKey] = setTimeout(compare, interval);
      } else {
        // "mouseleave"
        // do nothing if not already active
        if (!state.isActive) return;
        // unbind expensive mousemove event
        el.removeEventListener('mousemove', track);
        // if hoverIntent state is true, then call the mouseOut function after the specified delay
        state = {};
        handler();
      }
    };

    el.addEventListener('mouseenter', handleHover);
    el.addEventListener('mouseleave', handleHover);
  });
};

export default menuSlowdown;
