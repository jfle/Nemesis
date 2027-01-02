'use strict';

// Interface tones and the text-field bridge for the Android app (safe in a plain browser, where Android is absent).
// Moving focus to another control plays a short soft "move" tone; opening it (OK/Enter/click) plays a rising two-note
// "enter" tone. The page also tells the app when a text field is focused so a TV only opens its keyboard on OK/Enter.
const navTones = (() => {
  const fieldSelector = 'textarea,[contenteditable=""],[contenteditable="true"],input:not([type=checkbox]):not([type=radio]):not([type=range]):not([type=button]):not([type=submit]):not([type=reset]):not([type=file])';
  const isEditable = (el) => {
    const field = el?.closest?.(fieldSelector);
    return !!field && !field.disabled && !field.readOnly;
  };
  const controls = 'a[href],button,input,select,textarea,summary,video[controls],[tabindex]';
  let pointerAt = -1e9, interacted = false, lastEnter = -1e9, editing = false, refocusing = false;
  const call = (name, ...args) => { try { window.Android?.[name]?.(...args); } catch (e) { /* plain browser */ } };
  const enter = () => {
    const now = performance.now();
    if (now - lastEnter < 160) return;   // Enter can synthesise a click right after keydown: one tone only
    lastEnter = now;
    call('navSound', 'enter');
  };
  const markEditing = (on) => { if (on !== editing) { editing = on; call('editableFocus', on); } };
  /** Blur and focus the active text field again so Android WebView raises the keyboard for it (called by the app on TV OK/Enter). */
  window.__atlasRefocusField = () => {
    const active = document.activeElement;
    if (!isEditable(active)) return;
    refocusing = true;
    try { active.blur(); active.focus({ preventScroll: true }); } finally { refocusing = false; }
  };
  document.addEventListener('keydown', () => { interacted = true; }, true);
  document.addEventListener('pointerdown', () => { interacted = true; pointerAt = performance.now(); }, true);
  document.addEventListener('focusin', (event) => {
    if (refocusing) return;
    const el = event.target;
    if (!(el instanceof Element)) return;
    if (isEditable(el) || editing) markEditing(isEditable(el));
    if (!interacted || performance.now() - pointerAt < 600) return;   // first paint is silent; touch taps only play "enter"
    if (!el.matches(controls) || el.disabled || el.tabIndex < 0) return;
    call('navSound', 'move');
  }, true);
  document.addEventListener('focusout', (event) => { if (!refocusing && isEditable(event.target)) markEditing(false); }, true);
  document.addEventListener('keydown', (event) => {
    if (event.key !== 'Enter' || event.repeat || event.isComposing) return;
    const el = event.target;
    if (el instanceof Element && isEditable(el)) return;   // typing Enter into a field is not activating a control
    enter();
  }, true);
  document.addEventListener('click', enter, true);
  return { enter };
})();

const navigation = (() => {
  const body = document.body;
  const app = document.querySelector('#app');
  const shell = document.querySelector('#navigation');
  const drawer = document.querySelector('#tabs');
  const toggle = document.querySelector('#menu-toggle');
  const shade = document.querySelector('#menu-shade');
  const sheet = document.querySelector('#sheet');
  const links = [...drawer.querySelectorAll('a')];
  const selector = 'a[href],button,input,select,textarea,summary,video[controls],[tabindex]';
  // 6.20: TV & wide screens use a persistent glass rail; phones and tablets keep the overlay drawer.
  const RAIL_MIN_WIDTH = 1000;
  let returnTo = null;      // element to return to when leaving the drawer or the rail
  let verticalFocus = null;
  let column = null;
  let railMode = null;

  function controls(scope) {
    return [...scope.querySelectorAll(selector)].filter(el =>
      !el.disabled && el.tabIndex >= 0 && el.getClientRects().length && !el.closest('[inert],[hidden]'));
  }

  function focus(el) {
    if (!el) return;
    el.focus({ preventScroll: true });
    el.scrollIntoView({ block: 'nearest', inline: 'nearest' });
  }

  const isRail = () => body.classList.contains('nav-rail');
  const isTelevision = () => { try { return window.Android?.isTelevision?.() === true; } catch (e) { return false; } };
  const wantsRail = () => window.innerWidth >= RAIL_MIN_WIDTH || body.classList.contains('tv') || isTelevision();

  function menuLabel(open) {
    const fallback = open ? 'Close' : 'Menu';
    const key = open ? 'NAV_CLOSE' : 'NAV_MENU';
    const text = typeof t === 'function' ? t(key) : fallback;
    return !text || text === key ? fallback : text;
  }
  function setToggleLabel(open) {
    const text = menuLabel(open);
    toggle.setAttribute('aria-expanded', String(open));
    toggle.setAttribute('aria-label', text);
    const label = toggle.querySelector('span');
    if (label) label.textContent = text;
  }

  /** Switches between rail and drawer mode. Rail mode closes any open overlay and restores page interactivity. */
  function syncMode() {
    const wanted = wantsRail();
    if (wanted === railMode) return;
    railMode = wanted;
    if (wanted) {
      body.classList.remove('menu-open');
      shell.classList.remove('expanded');
      shell.removeAttribute('role');
      shell.removeAttribute('aria-modal');
      shade.hidden = true;
      app.inert = false;
      returnTo = null;
      setToggleLabel(false);
    } else if (!shade.hidden) {
      close(null);
    }
    body.classList.toggle('nav-rail', wanted);
  }

  // Visible box of a control; items scrolled out of a horizontal strip do not count as the next row's first item.
  function navBox(el) {
    const rect = el.getBoundingClientRect();
    if (rect.width <= 0 || rect.height <= 0) return null;
    const strip = el.closest('.scroller,.chips');
    if (!strip) return { left: rect.left, right: rect.right, top: rect.top, bottom: rect.bottom, width: rect.width, height: rect.height };
    const bounds = strip.getBoundingClientRect();
    const left = Math.max(rect.left, bounds.left), right = Math.min(rect.right, bounds.right);
    if (right - left < 4) return null;
    return { left, right, top: rect.top, bottom: rect.bottom, width: right - left, height: rect.height };
  }

  // On a page that is not split into side-by-side columns, Down/Up lands on the leftmost control of the next row.
  function moveToAdjacentRow(current, list, key) {
    const from = navBox(current) || current.getBoundingClientRect();
    const down = key === 'ArrowDown';
    const rows = [];
    for (const el of list) {
      if (el === current || el.contains(current) || current.contains(el)) continue;
      const rect = navBox(el);
      if (!rect) continue;
      const gap = down ? rect.top - from.bottom : from.top - rect.bottom;
      if (gap < -4) continue;
      rows.push({ el, rect, gap: Math.max(0, gap) });
    }
    if (!rows.length) return null;
    rows.sort((a, b) => a.gap - b.gap);
    const nearest = rows[0];
    // Members of the nearest row share its vertical band; ignore controls that belong to a later row.
    const first = nearest.rect;
    const row = rows.filter(({ rect, gap }) => gap <= nearest.gap + 18 &&
      ((Math.min(rect.bottom, first.bottom) - Math.max(rect.top, first.top) > Math.min(rect.height, first.height) / 2) ||
       Math.abs(rect.top - first.top) <= 8));
    row.sort((a, b) => a.rect.left - b.rect.left || a.rect.top - b.rect.top || a.rect.height - b.rect.height);
    return (row[0] || nearest).el;
  }

  function moveVertically(current, list, key, keepColumn = false) {
    if (!keepColumn) return moveToAdjacentRow(current, list, key);
    const from = current.getBoundingClientRect();
    if (verticalFocus !== current) column = (from.left + from.right) / 2;
    const down = key === 'ArrowDown';
    const candidates = list.flatMap(el => {
      if (el === current) return [];
      const rect = el.getBoundingClientRect();
      const gap = down ? rect.top - from.bottom : from.top - rect.bottom;
      if (gap < -2) return [];
      const strip = el.closest('.scroller,.chips');
      const bounds = strip?.getBoundingClientRect();
      const left = bounds ? Math.max(rect.left, bounds.left) : rect.left;
      const right = bounds ? Math.min(rect.right, bounds.right) : rect.right;
      if (right <= left) return [];
      return [{ el, rect, gap, left, right }];
    });
    const first = candidates.reduce((nearest, item) => !nearest || item.gap < nearest.gap ? item : nearest, null);
    if (!first) return null;

    // Inside a side-by-side panel keep its column position between rows.
    let best = first, bestDistance = Infinity, bestCenter = Infinity;
    for (const item of candidates) {
      const overlap = Math.min(first.rect.bottom, item.rect.bottom) - Math.max(first.rect.top, item.rect.top);
      if (overlap <= Math.min(first.rect.height, item.rect.height) / 2) continue;
      const distance = Math.max(0, item.left - column, column - item.right);
      const center = Math.abs((item.left + item.right) / 2 - column);
      if (distance < bestDistance || (distance === bestDistance && center < bestCenter)) {
        best = item; bestDistance = distance; bestCenter = center;
      }
    }
    return best.el;
  }

  // Side-by-side panels (title details and the episodes column, stream lists): Up and Down stay in the panel the
  // focus is in. Only at its top or bottom does focus leave, and never into a panel beside it.
  const COLUMN = '.mleft,.mright,[data-nav-column]';
  function besides(a, b) {
    const ra = a.getBoundingClientRect(), rb = b.getBoundingClientRect();
    return Math.min(ra.right, rb.right) - Math.max(ra.left, rb.left) <= 0;
  }
  // Title panels only act as columns when they actually sit side by side; stacked on a narrow screen they are ordinary rows.
  function columnOf(el) {
    const col = el.closest(COLUMN);
    if (!col) return null;
    if (col.matches('.mleft,.mright')) {
      const other = document.querySelector(col.classList.contains('mleft') ? '.mright' : '.mleft');
      // Side-by-side panels navigate as columns; stacked panels on a narrow screen are ordinary rows.
      if (!other || !besides(other, col)) return null;
    }
    return col;
  }
  // Settings cards sit in two columns but read as one list: Up and Down go through every row of a card, then on to the
  // next or previous card, so no option is skipped. Left and Right still cross between the columns.
  function moveInSections(current, list, key) {
    const section = current.closest('.settings-grid > *');
    if (!section) return null;
    const inside = moveToAdjacentRow(current, list.filter(el => section.contains(el)), key);
    if (inside) return inside;
    const down = key === 'ArrowDown';
    for (let next = section; (next = down ? next.nextElementSibling : next.previousElementSibling);) {
      const items = list.filter(el => next.contains(el) && navBox(el));
      if (!items.length) continue;
      const edge = el => { const r = el.getBoundingClientRect(); return down ? r.top : -r.bottom; };
      const first = items.reduce((a, b) => edge(b) < edge(a) - 4 ? b : a);
      const box = first.getBoundingClientRect();
      // Several controls can share that first row: start at its left end, as everywhere else.
      return items.filter(el => { const r = el.getBoundingClientRect(); return Math.min(r.bottom, box.bottom) - Math.max(r.top, box.top) > Math.min(r.height, box.height) / 2; })
        .reduce((a, b) => b.getBoundingClientRect().left < a.getBoundingClientRect().left ? b : a);
    }
    return moveToAdjacentRow(current, list.filter(el => !el.closest('.settings-grid')), key);
  }

  function moveInColumn(current, list, key) {
    if (sheet.hidden && current.closest('.settings-grid')) return moveInSections(current, list, key);
    const col = columnOf(current);
    if (!col) return moveVertically(current, list, key);
    const inside = moveVertically(current, list.filter(el => col.contains(el)), key, true);
    if (inside) return inside;
    const outside = list.filter(el => {
      if (col.contains(el)) return false;
      const other = columnOf(el);
      return !other || other.contains(col) || !besides(other, col);
    });
    const next = moveVertically(current, outside, key);
    if (!next && key === 'ArrowDown') col.dispatchEvent(new CustomEvent('nav-end', { bubbles: true }));
    return next;
  }

  function open() {
    if (isRail() || !shade.hidden || !sheet.hidden || body.classList.contains('playing')) return;
    returnTo = app.contains(document.activeElement) ? document.activeElement : null;
    body.classList.add('menu-open');
    shell.classList.add('expanded');
    setToggleLabel(true);
    shell.setAttribute('role', 'dialog');
    shell.setAttribute('aria-modal', 'true');
    shade.hidden = false;
    app.inert = true;
    focus(links.includes(document.activeElement) ? document.activeElement : drawer.querySelector('[aria-current]') || links[0]);
  }

  function close(target = returnTo?.isConnected ? returnTo : toggle) {
    // Rail mode has no overlay to close; a null target from navigation also clears the remembered page control.
    if (isRail()) { returnTo = null; return false; }
    if (shade.hidden) return false;
    body.classList.remove('menu-open');
    shell.classList.remove('expanded');
    setToggleLabel(false);
    shell.removeAttribute('role');
    shell.removeAttribute('aria-modal');
    shade.hidden = true;
    app.inert = false;
    returnTo = null;
    if (target) focus(target);
    return true;
  }

  /** Moves focus from the page into the persistent rail, remembering the page control for Right/back. */
  function enterRail() {
    if (!isRail()) return false;
    const current = document.activeElement;
    if (app.contains(current) && current.matches(selector)) returnTo = current;
    const target = drawer.querySelector('[aria-current]') || links[0];
    focus(target);
    return true;
  }

  /** Returns from the persistent rail to the page control that opened it, or the first page control. */
  function leaveRail() {
    const target = returnTo?.isConnected ? returnTo : (controls(app)[0] || toggle);
    returnTo = null;
    if (target) focus(target);
  }

  toggle.onclick = () => { if (!isRail()) (shade.hidden ? open() : close()); };
  shade.onclick = () => { if (!isRail()) close(); };
  drawer.addEventListener('click', event => {
    const link = event.target.closest('a');
    if (!link) return;
    close(null);
    if (location.hash === link.hash) focus(controls(app)[0] || (isRail() ? links[0] : toggle));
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
    if (el.matches('video')) return true;
    // A range slider keeps Left/Right to change its value; Up/Down leave it for the next/previous row.
    if (el.matches('input[type=range]')) return key === 'ArrowLeft' || key === 'ArrowRight';
    if (el.matches('select')) return CSS.supports('selector(:open)') && el.matches(':open');
    if (!el.matches('textarea,input') || el.type === 'checkbox' || el.type === 'radio') return false;
    if (el.selectionStart === null) return key === 'ArrowLeft' || key === 'ArrowRight';
    if (key === 'ArrowLeft') return el.selectionStart > 0;
    if (key === 'ArrowRight') return el.selectionEnd < el.value.length;
    return el.matches('textarea') && (key === 'ArrowUp' ? el.selectionStart > 0 : el.selectionEnd < el.value.length);
  }

  function moveSideways(current, list, key) {
    const from = current.getBoundingClientRect();
    const forward = key === 'ArrowRight';
    let best = null, lowest = Infinity;
    for (const el of list) {
      if (el === current) continue;
      const r = el.getBoundingClientRect();
      const distance = forward ? r.left - from.right : from.left - r.right;
      if (distance < -2) continue;
      const overlap = Math.min(r.bottom, from.bottom) - Math.max(r.top, from.top);
      if (overlap <= 0) continue;
      const strip = el.closest('.scroller,.chips');
      if (strip && !strip.contains(current)) {
        const bounds = strip.getBoundingClientRect();
        if (r.right <= bounds.left || r.left >= bounds.right) continue;
      }
      const alignment = Math.abs((r.top + r.bottom - from.top - from.bottom) / 2);
      const score = Math.max(0, distance) + alignment * 0.25;
      if (score < lowest) { best = el; lowest = score; }
    }
    return best;
  }

  document.addEventListener('keydown', event => {
    const key = event.key, current = document.activeElement;
    if (event.defaultPrevented || event.altKey || event.ctrlKey || event.metaKey || event.isComposing) return;
    if (isRail() && !shade.hidden) close(null);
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
      if (isRail()) {
        if (key === 'ArrowRight') { leaveRail(); return; }
        if (key === 'ArrowLeft') return;
        const items = controls(drawer);
        const index = items.indexOf(current);
        if (key === 'ArrowUp') focus(items[Math.max(0, (index < 0 ? 0 : index) - 1)]);
        else if (key === 'ArrowDown') focus(items[Math.min(items.length - 1, index < 0 ? 0 : index + 1)]);
        return;
      }
      if (key === 'ArrowRight') {
        const target = returnTo?.isConnected ? returnTo : null;
        close(null);
        focus(target || controls(app)[0] || toggle);
      } else if (key === 'ArrowLeft') {
        open();
      } else if (current === toggle && shade.hidden && !controls(drawer).length) {
        open();
      } else {
        const items = controls(shell);
        focus(items[Math.max(0, Math.min(items.length - 1, items.indexOf(current) + (key === 'ArrowUp' ? -1 : 1)))]);
      }
      return;
    }
    // A Library grid has uniform columns. Move by index instead of measuring
    // every poster (including offscreen rows) on every remote key repeat.
    if (sheet.hidden && current.matches('#libbody [data-lib]')) {
      const grid = current.parentElement;
      const cells = grid.children;
      const columns = Math.max(1, getComputedStyle(grid).gridTemplateColumns.split(' ').filter(Boolean).length);
      const i = Array.prototype.indexOf.call(cells, current);
      const rowIndex = Math.floor(i / columns);
      if (key === 'ArrowDown') {
        const nextRow = cells[(rowIndex + 1) * columns];
        if (nextRow) { verticalFocus = null; focus(nextRow); }
        return;
      }
      if (key === 'ArrowUp') {
        if (rowIndex > 0) { verticalFocus = null; focus(cells[(rowIndex - 1) * columns]); return; }
      } else if (key === 'ArrowLeft') {
        if (i % columns === 0) { if (isRail()) enterRail(); else open(); return; }
        verticalFocus = null; focus(cells[i - 1]); return;
      } else if (key === 'ArrowRight') {
        if (i === cells.length - 1 || (i + 1) % columns === 0) return;
        verticalFocus = null; focus(cells[i + 1]); return;
      }
    }
    const list = controls(sheet.hidden ? app : sheet);
    if (!list.includes(current)) { focus(list[0] || (isRail() ? drawer.querySelector('[aria-current]') || links[0] : toggle)); return; }
    const vertical = key === 'ArrowUp' || key === 'ArrowDown';
    const next = vertical ? moveInColumn(current, list, key) : moveSideways(current, list, key);
    verticalFocus = vertical ? next : null;
    if (next) focus(next);
    else if (key === 'ArrowLeft' && sheet.hidden && !body.classList.contains('playing')) {
      if (isRail()) enterRail(); else open();
    } else if (key === 'ArrowUp' && sheet.hidden && !body.classList.contains('playing') && !isRail()) focus(toggle);
  });

  // The collapsed menu button hides while the page scrolls down and comes back on the way up or at the top.
  // (Rail mode has no floating button; the rail itself never hides.)
  let lastY = window.scrollY;
  window.addEventListener('scroll', () => {
    const y = window.scrollY;
    if (y < 60) body.classList.remove('nav-away');
    else if (y > lastY + 4) body.classList.add('nav-away');
    else if (y < lastY - 24) body.classList.remove('nav-away');
    lastY = y;
  }, { passive: true });
  window.addEventListener('hashchange', () => body.classList.remove('nav-away'));

  window.addEventListener('resize', syncMode);
  // app.js adds the `tv` class after this script; observe it so TV mode always gets the rail.
  new MutationObserver(() => { if (wantsRail() !== railMode) syncMode(); }).observe(body, { attributes: true, attributeFilter: ['class'] });
  syncMode();
  setToggleLabel(false);

  return { close, remember, restore, controls, focus, isRail, enterRail, leaveRail, syncMode };
})();
