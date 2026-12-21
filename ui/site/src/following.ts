import { loadCssPath } from 'common/assets';
import { icons } from 'common/icons';
import { wsOnOpen, wsSend } from 'common/ws';
import { i18n } from 'i18n';
import { pubsub } from './pubsub';
import { initiatingHtml } from './util';

interface UserData {
  id: string;
  name: string;
  patron?: boolean;
  playing?: boolean;
}

export function initFollowingApp(): void {
  let users: Record<string, UserData> = {};
  let booted = false;

  const toggleEl = document.getElementById('following-toggle');
  const app = document.getElementById('following-app');
  if (!toggleEl || !app) return;

  const redraw = () => {
    const values = Object.values(users);
    app.innerHTML = `
      <div class="following-wrap">
        ${
          values.length
            ? values
                .map(user => {
                  const url = `/@/${user.name}`;

                  const tvLink = user.playing
                    ? `<a class="following-tv" data-icon="${icons.television}" href="${url}/tv" title="${i18n('playingRightNow')}"></a>`
                    : '';

                  return `
            <div class="following-row">
              <a class="following-user" data-pt-pos="s" href="${url}">
                <span class="user-link ulpt" data-href="${url}">
                <i class="line${user.patron ? ' patron' : ''}"></i> ${user.name}
                </span>
              </a>${tvLink}
            </div>`;
                })
                .join('')
            : `<span class="no-online text" data-icon="${icons.infoCircle}">${i18n('noFriendsOnline')}</span>`
        }
          <a class="more text is-after" data-icon="${icons.right}" href="/@/${document.body.dataset.user}/following">${i18n('allYouFollow')}</a>
      </div>
    `;
  };

  const add = (name: string, patron: boolean | undefined): UserData => {
    const id = name.toLowerCase();
    if (!users[id])
      users[id] = {
        id,
        name,
        patron,
      };

    return users[id];
  };
  const remove = (name: string): void => {
    delete users[name.toLowerCase()];
  };

  const setupListeners = () => {
    pubsub.on('socket.in.following_onlines', (_, d: any) => {
      users = {};
      const names: string[] = d.d || [];
      const playing: string[] = d.playing || [];
      const patrons: string[] = d.patrons || [];

      names.forEach(name => {
        const id = name.toLowerCase();
        add(name, patrons.includes(id)).playing = playing.includes(id);
      });

      redraw();
    });
    pubsub.on('socket.in.following_enters', (_: unknown, d: any) => {
      add(d.d, d.patron);

      redraw();
    });
    pubsub.on('socket.in.following_leaves', name => {
      remove(name);

      redraw();
    });
    const setPlaying = (id: string, playing: boolean) => {
      const user = users[id.toLowerCase()];
      if (user) {
        user.playing = playing;
        redraw();
      }
    };
    pubsub.on('socket.in.following_playing', id => setPlaying(id, true));
    pubsub.on('socket.in.following_stopped_playing', id => setPlaying(id, false));
  };

  const handleToggleClick = () => {
    if (booted) return;
    booted = true;
    app.innerHTML = initiatingHtml;
    setupListeners();
    loadCssPath('misc.following').then(() => {
      // resubscribe on every reconnect, lila-ws subscribes per connection
      wsOnOpen(() => wsSend('following_onlines'));
    });
  };

  toggleEl?.addEventListener('click', handleToggleClick, { once: true });
}
