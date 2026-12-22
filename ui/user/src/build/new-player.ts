// preload so that highligh animations can play right away
setTimeout(() => {
  document
    .querySelector('#top .dasher .toggle')
    ?.dispatchEvent(new MouseEvent('mouseover', { bubbles: true }));
}, 500);

// dasher preferences
document.querySelectorAll(".row[href='']").forEach(row => {
  row.addEventListener('click', e => {
    e.stopPropagation();
    e.preventDefault();
    document.querySelector<HTMLElement>('.dasher > .toggle')?.click();
    window.scrollTo(0, 0);
    setTimeout(triggerHighlights, 500);
  });
});

function triggerHighlights(): void {
  const allSubs = document.querySelectorAll<HTMLElement>('.subs .sub');
  const subs = Array.from(allSubs).slice(-3);

  subs.forEach((el, i) => {
    const className = `highlight-${i + 1}`;

    if (!el.classList.contains(className)) {
      el.classList.add(className);
    }
  });
}
