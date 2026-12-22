import { Textcomplete } from '@textcomplete/core';
import { TextareaEditor } from '@textcomplete/textarea';
import { delegate } from 'common/delegate';
import { i18n } from 'i18n';
import { setupTranslator } from 'i18n/translator';

window.lishogi.ready.then(() => {
  const forum = document.querySelector('.forum');

  delegate<HTMLAnchorElement>(forum, 'click', 'a.delete', (link, e) => {
    e.preventDefault();
    const post = link.closest<HTMLElement>('.forum-post')!;
    if (post.classList.contains('deleting')) return;
    post.classList.add('deleting');
    window.lishogi.xhr
      .json('POST', link.href)
      .then(res => {
        if (res.redirect) window.lishogi.redirect(res.redirect);
        else post.style.display = 'none';
      })
      .catch(() => {
        post.classList.remove('deleting');
        window.lishogi.announce({ msg: i18n('failedToDeletePost') });
      });
  });

  delegate<HTMLButtonElement>(forum, 'click', 'form.unsub button', (button, e) => {
    e.preventDefault();
    const form = button.form!;
    if (form.classList.contains('loading')) return;
    form.classList.add('loading');
    window.lishogi.xhr
      .text('POST', form.action, {
        url: {
          unsub: button.dataset.unsub,
        },
      })
      .then(() => {
        form.classList.toggle('on');
        form.classList.toggle('off');
      })
      .catch(() => window.lishogi.announce({ msg: i18n('failedToUpdateSubscription') }))
      .finally(() => form.classList.remove('loading'));
  });

  document.querySelectorAll('.edit.button, .edit-post-cancel').forEach(button => {
    button.addEventListener('click', e => {
      e.preventDefault();

      const post = button.closest('.forum-post')!;
      const message = post.querySelector<HTMLElement>('.forum-post__message')!;
      const form = post.querySelector<HTMLFormElement>('form.edit-post-form')!;
      const textarea = form.querySelector('textarea')!;
      const editing = form.style.display !== 'block';
      const { height } = getComputedStyle(message);

      form.reset();
      form.style.display = editing ? 'block' : 'none';
      message.style.display = editing ? 'none' : 'block';
      if (editing) {
        const { paddingTop, paddingBottom } = getComputedStyle(textarea);
        const borders = textarea.offsetHeight - textarea.clientHeight;
        textarea.style.height = `calc(${height} + ${paddingTop} + ${paddingBottom} + ${borders}px)`;
      }
    });
  });

  const setupTextcomplete = (textarea: HTMLTextAreaElement) => {
    const topicId = textarea.getAttribute('data-topic');

    if (!topicId) return;

    const searchCandidates = (term: string, candidateUsers: string[]) =>
      candidateUsers.filter((user: string) => user.toLowerCase().startsWith(term.toLowerCase()));

    // We only ask the server for the thread participants once the user has clicked the text box as most hits to the
    // forums will be only to read the thread. So the 'thread participants' starts out empty until the post text area
    // is focused.
    let threadParticipants: Promise<string[]> | undefined;
    const loadParticipants = (): Promise<string[]> =>
      (threadParticipants ||= window.lishogi.xhr
        .json('GET', `/forum/participants/${topicId}`)
        .catch(() => {
          threadParticipants = undefined;
          return [];
        }));
    loadParticipants();

    new Textcomplete(new TextareaEditor(textarea), [
      {
        index: 2,
        match: /(^|\s)@(|[a-zA-Z_-][\w-]{0,19})$/,
        search: (term: string, callback: (names: string[]) => void) => {
          // Initially we only autocomplete by participants in the thread. As the user types more,
          // we can autocomplete against all users on the site.
          loadParticipants().then(participants => {
            const forumParticipantCandidates = searchCandidates(term, participants);

            if (forumParticipantCandidates.length != 0) {
              // We always prefer a match on the forum thread participants' usernames
              callback(forumParticipantCandidates);
            } else if (term.length >= 3) {
              // We fall back to every site user after 3 letters of the username have been entered
              // and there are no matches in the forum thread participants

              window.lishogi.xhr
                .json(
                  'GET',
                  '/api/player/autocomplete',
                  { url: { term } },
                  {
                    cache: 'default',
                  },
                )
                .then(candidateUsers => callback(searchCandidates(term, candidateUsers)))
                .catch(error => {
                  console.error('Autocomplete request failed:', error);
                  callback([]);
                });
            } else {
              callback([]);
            }
          });
        },
        replace: (mention: string) => `$1@${mention} `,
      },
    ]);
  };
  document.querySelectorAll<HTMLTextAreaElement>('.post-text-area').forEach(textarea => {
    textarea.addEventListener('focus', () => setupTextcomplete(textarea), { once: true });
  });

  delegate(forum, 'click', '.reactions-auth button', button => {
    const href = button.getAttribute('data-href');
    if (href) {
      const rels = button.parentElement!;
      if (rels.classList.contains('loading')) return;
      rels.classList.add('loading');
      fetch(href, { method: 'post', credentials: 'same-origin' })
        .then(res => {
          if (res.ok) return res.text();
          else throw res.statusText;
        })
        .then(html => {
          rels.outerHTML = html;
        })
        .catch(() => {
          window.lishogi.announce({ msg: i18n('failedToReact') });
          rels.classList.remove('loading');
        });
    }
  });

  document.querySelectorAll<HTMLImageElement>('.forum-post__message img.embed').forEach(img => {
    img.addEventListener('click', event => {
      const target = event.currentTarget as HTMLImageElement;
      if (target.src) {
        window.open(target.src, '_blank');
      }
    });
  });

  setTimeout(() => {
    setupTranslator('.forum-post__message, .title-wrap h1');
  }, 0);
});
