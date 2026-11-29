'use strict';

const navigation = (() => {
  const app = document.querySelector('#app');
  const shell = document.querySelector('#navigation');
  const drawer = document.querySelector('#tabs');
  const toggle = document.querySelector('#menu-toggle');
  const shade = document.querySelector('#menu-shade');
  const sheet = document.querySelector('#sheet');
  const links = [...drawer.querySelectorAll('a')];
  const selector = 'a[href],button,input,select,textarea,summary,video[controls]';
  let returnTo = null;

  function controls(scope) {
    return [...scope.querySelectorAll(selector)].filter(el =>
      !el.disabled && el.tabIndex >= 0 && el.getClientRects().length && !el.closest('[inert],[hidden]'));
  }

  function focus(el) {
    if (!el) return;
    el.focus({ preventScroll: true });
    el.scrollIntoView({ block: 'nearest', inline: 'nearest' });
  }

  function open() {
    if (!shade.hidden || !sheet.hidden || document.body.classList.contains('playing')) return;
    returnTo = app.contains(document.activeElement) ? document.activeElement : null;
    document.body.classList.add('menu-open');
    shell.classList.add('expanded');
    toggle.setAttribute('aria-expanded', 'true');
    toggle.querySelector('span').textContent = 'Close';
    shell.setAttribute('role', 'dialog');
    shell.setAttribute('aria-modal', 'true');
    shade.hidden = false;
    app.inert = true;
    focus(drawer.querySelector('[aria-current]') || links[0]);
  }

  function close(target = returnTo?.isConnected ? returnTo : toggle) {
    if (shade.hidden) return false;
    document.body.classList.remove('menu-open');
    shell.classList.remove('expanded');
    toggle.setAttribute('aria-expanded', 'false');
    toggle.querySelector('span').textContent = 'Menu';
    shell.removeAttribute('role');
    shell.removeAttribute('aria-modal');
    shade.hidden = true;
    app.inert = false;
    returnTo = null;
    if (target) focus(target);
    return true;
  }

  toggle.onclick = () => shade.hidden ? open() : close();
  shade.onclick = () => close();
  drawer.addEventListener('click', event => {
    const link = event.target.closest('a');
    if (!link) return;
    close(null);
    if (location.hash === link.hash) focus(controls(app)[0] || toggle);
  });

  // A refresh can replace every node in a page. Match the same action and item,
  // even if its status, percentage or place in the list has changed.
  function bookmark(root, active) {
    if (!root.contains(active) || !active.matches(selector)) return null;
    const keys = [...active.attributes].filter(a => a.name === 'id' || a.name === 'href' ||
      (a.name.startsWith('data-') && !['data-status','data-state','data-watched'].includes(a.name)));
    const match = active.localName + keys.map(a => '[' + a.name + '=' + CSS.escape(a.value) + ']').join('');
    const index = controls(root).indexOf(active);
    return { match: keys.length ? match : '', index };
  }

  function restore(root, mark, scroll = false) {
    if (!mark) return;
    const elements = controls(root);
    const atIndex = elements[Math.min(mark.index, elements.length - 1)];
    const next = mark.match && !atIndex?.matches(mark.match)
      ? elements.find(el => el.matches(mark.match)) || atIndex : atIndex;
    if (scroll) focus(next);
    else next?.focus({ preventScroll: true });
  }

  function remember(root) {
    const mark = bookmark(root, document.activeElement);
    return () => restore(root, mark);
  }

  // Returning from a title should land on the same poster, including after a
  // horizontal shelf was scrolled. Keep the mark on this history entry.
  app.addEventListener('click', event => {
    const source = event.target.closest('a[href^="#/"],[data-lib]');
    if (source) history.replaceState({ ...history.state, focus: bookmark(app, source) }, '');
  }, true);

  function keepsArrow(el, key) {
    if (el.matches('video,input[type=range]')) return true;
    if (el.matches('select')) return CSS.supports('selector(:open)') && el.matches(':open');
    if (!el.matches('textarea,input') || el.type === 'checkbox' || el.type === 'radio') return false;
    if (el.selectionStart === null) return key === 'ArrowLeft' || key === 'ArrowRight';
    if (key === 'ArrowLeft') return el.selectionStart > 0;
    if (key === 'ArrowRight') return el.selectionEnd < el.value.length;
    return el.matches('textarea') && (key === 'ArrowUp' ? el.selectionStart > 0 : el.selectionEnd < el.value.length);
  }

  function adjacent(current, list, key) {
    const from = current.getBoundingClientRect();
    const horizontal = key === 'ArrowLeft' || key === 'ArrowRight';
    const forward = key === 'ArrowRight' || key === 'ArrowDown';
    const start = horizontal ? 'left' : 'top', end = horizontal ? 'right' : 'bottom';
    const near = horizontal ? 'top' : 'left', far = horizontal ? 'bottom' : 'right';
    let best = null, lowest = Infinity;
    for (const el of list) {
      if (el === current) continue;
      const r = el.getBoundingClientRect();
      const distance = forward ? r[start] - from[end] : from[start] - r[end];
      if (distance < -2) continue;
      const overlap = Math.min(r[far], from[far]) - Math.max(r[near], from[near]);
      // Moving sideways stays in the same row; vertical movement can also
      // reach staggered controls in a settings grid or a wrapped action group.
      if (horizontal && overlap <= 0) continue;
      const strip = el.closest('.scroller,.chips');
      if (strip && (!horizontal || !strip.contains(current))) {
        const bounds = strip.getBoundingClientRect();
        if (r.right <= bounds.left || r.left >= bounds.right) continue;
      }
      const alignment = Math.abs((r[near] + r[far] - from[near] - from[far]) / 2);
      const score = Math.max(0, distance) + (overlap > 0 ? alignment * 0.25 : 3 * alignment);
      if (score < lowest) { best = el; lowest = score; }
    }
    return best;
  }

  document.addEventListener('keydown', event => {
    const key = event.key, current = document.activeElement;
    if (event.defaultPrevented || event.altKey || event.ctrlKey || event.metaKey || event.isComposing) return;
    if (key === 'Escape' && !shade.hidden) { event.preventDefault(); close(); return; }
    if (key === 'Tab' && !shade.hidden) {
      const items = controls(shell);
      if (event.shiftKey && current === items[0]) { event.preventDefault(); focus(items.at(-1)); }
      if (!event.shiftKey && current === items.at(-1)) { event.preventDefault(); focus(items[0]); }
      return;
    }
    if (!['ArrowLeft','ArrowUp','ArrowRight','ArrowDown'].includes(key) || event.shiftKey || keepsArrow(current, key)) return;
    event.preventDefault();
    if (!shade.hidden || shell.contains(current)) {
      if (key === 'ArrowRight') {
        const target = returnTo?.isConnected ? returnTo : null;
        close(null);
        focus(target || controls(app)[0] || toggle);
      } else if (key === 'ArrowLeft' || (current === toggle && shade.hidden)) {
        open();
      } else {
        const items = controls(shell);
        focus(items[Math.max(0, Math.min(items.length - 1, items.indexOf(current) + (key === 'ArrowUp' ? -1 : 1)))]);
      }
      return;
    }
    const list = controls(sheet.hidden ? app : sheet);
    if (!list.includes(current)) { focus(list[0] || toggle); return; }
    const next = adjacent(current, list, key);
    if (next) focus(next);
    else if (key === 'ArrowLeft' && sheet.hidden && !document.body.classList.contains('playing')) open();
    else if (key === 'ArrowUp' && sheet.hidden && !document.body.classList.contains('playing')) focus(toggle);
  });

  return { close, remember, restore, controls, focus };
})();
