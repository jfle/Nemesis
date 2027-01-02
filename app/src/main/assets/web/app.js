'use strict';
/* AtlasMedia Player app — Offline media library. */

const APP = !!window.Android; // running inside the AtlasMedia Player Android app
// ---------------------------------------------------------------- helpers
const $ = (s, el = document) => el.querySelector(s);
const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const fmt = (n) => { if (!n && n !== 0) return ''; const u = ['B', 'KB', 'MB', 'GB', 'TB']; let i = 0; while (n >= 1024 && i < 4) { n /= 1024; i++; } return `${n.toFixed(n >= 100 || i < 2 ? 0 : 1)} ${u[i]}`; };
const code = (s, e) => `S${String(s).padStart(2, '0')}E${String(e).padStart(2, '0')}`;
const mediaUrl = (rel) => `/media/${rel.split('/').map(encodeURIComponent).join('/')}`;
const vttUrl = (rel) => `/vtt/${rel.split('/').map(encodeURIComponent).join('/')}`;
const LANGS = { ell: 'Ελληνικά', eng: 'English' };

async function api(path, body) {
  const r = await fetch(path, body === undefined ? {} : { method: 'POST', headers: { 'Content-Type': 'application/json', 'X-Nemesis': '1' }, body: JSON.stringify(body) });
  const j = await r.json().catch(() => ({}));
  if (!r.ok) throw new Error(j.error || `HTTP ${r.status}`);
  return j;
}

// 6.0: light or dark theme (a device preference, kept in this browser) and ambient light from the artwork on screen.
const THEME_KEY = 'nemesis-theme';
// 6.20: liquid glass material. The pure AtlasGlass module (glass.js) derives every surface from the two
// Settings values (transparency 0..100 and tint) so overlays, chrome and content stay consistent in both themes.
const GLASS_COLOR_DEFAULT = (window.AtlasGlass || {}).COLOR_DEFAULT || '#232646';
const GLASS_TRANSPARENCY_DEFAULT = (window.AtlasGlass || {}).TRANSPARENCY_DEFAULT ?? 38;
let GLASS_STATE = { color: GLASS_COLOR_DEFAULT, transparency: GLASS_TRANSPARENCY_DEFAULT };
function applyGlass(settings) {
  const s = settings || {};
  const G = window.AtlasGlass;
  if (!G) return;
  if (s.glassColor !== undefined) GLASS_STATE.color = G.normalizeColor(s.glassColor);
  if (s.glassTransparency !== undefined) GLASS_STATE.transparency = G.normalizeTransparency(s.glassTransparency);
  if (!document.body) return;
  const light = document.documentElement.dataset.theme === 'light';
  const tokens = G.tokens({ color: GLASS_STATE.color, transparency: GLASS_STATE.transparency }, { light, tv: document.body.classList.contains('tv') });
  for (const [key, value] of Object.entries(tokens.vars)) document.body.style.setProperty(key, value);
}
window.applyGlass = applyGlass;
function applyTheme(choice = localStorage.getItem(THEME_KEY) || 'dark') {
  const light = choice === 'light' || (choice === 'system' && matchMedia('(prefers-color-scheme: light)').matches);
  document.documentElement.dataset.theme = light ? 'light' : 'dark';
  document.querySelector('meta[name="theme-color"]')?.setAttribute('content', light ? '#eef0fa' : '#060711');
  applyGlass();
  try { window.Android?.setChromeTheme?.(light); } catch (e) { /* plain browser */ }
}
applyTheme();
matchMedia('(prefers-color-scheme: light)').addEventListener?.('change', () => applyTheme());
function setAmbient(url) {
  const b = document.body;
  if (url && /^(https?:|\/)/.test(url)) { b.style.setProperty('--ambient', `url("${url.replace(/["\\\n]/g, '')}")`); b.classList.add('has-ambient'); }
  else b.classList.remove('has-ambient');
}

const ICON = {
  info: '<svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="9"/><path d="M12 11v5m0-8h.01"/></svg>',
  calendar: '<svg viewBox="0 0 24 24"><rect x="3" y="5" width="18" height="16" rx="2"/><path d="M7 3v4m10-4v4M3 10h18m-14 5h2m3 0h2m3 0h1"/></svg>',
  settings: '<svg viewBox="0 0 24 24"><path d="M4 6h16M4 12h16M4 18h16"/><circle cx="9" cy="6" r="2" fill="var(--bg)"/><circle cx="15" cy="12" r="2" fill="var(--bg)"/><circle cx="9" cy="18" r="2" fill="var(--bg)"/></svg>',
  refresh: '<svg viewBox="0 0 24 24" style="width:22px;height:22px;fill:none;stroke:currentColor;stroke-width:2"><path d="M20 11a8 8 0 10-2.3 5.7M20 4v7h-7"/></svg>',
  cc: '<svg viewBox="0 0 24 24"><rect x="3" y="5" width="18" height="14" rx="2.5"/><path d="M10.5 10.2a2.3 2.3 0 1 0 0 3.6M17 10.2a2.3 2.3 0 1 0 0 3.6"/></svg>',
  down: '<svg viewBox="0 0 24 24"><path d="M12 4v11m0 0l-4.5-4.5M12 15l4.5-4.5M5 20h14"/></svg>',
  check: '<svg viewBox="0 0 24 24"><rect x="5" y="2.5" width="14" height="19" rx="2.5"/><path d="M9 12l2.2 2.2L15.5 10"/></svg>',
  ok: '<svg viewBox="0 0 24 24"><path d="M5 12.5l4.5 4.5L19 7.5"/></svg>',
  err: '<svg viewBox="0 0 24 24"><circle cx="12" cy="12" r="9"/><path d="M12 7.5v5.5M12 16.5v.01"/></svg>',
  play: '<svg viewBox="0 0 24 24"><path d="M7 4.5v15l12.5-7.5z" fill="currentColor" stroke="none"/></svg>',
  chev: '<svg viewBox="0 0 24 24"><path d="M9 5l7 7-7 7"/></svg>',
  back: '<svg viewBox="0 0 24 24"><path d="M15 5l-7 7 7 7"/></svg>',
  trash: '<svg viewBox="0 0 24 24"><path d="M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13"/></svg>',
  pause: '<svg viewBox="0 0 24 24"><path d="M8 5v14M16 5v14"/></svg>',
  x: '<svg viewBox="0 0 24 24"><path d="M6 6l12 12M18 6L6 18"/></svg>',
  spark: '<svg viewBox="0 0 24 24"><path d="M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8z"/></svg>',
  search: '<svg viewBox="0 0 24 24"><circle cx="11" cy="11" r="7"/><path d="M20 20l-3.5-3.5"/></svg>',
  hd: '<svg viewBox="0 0 24 24"><rect x="3" y="5" width="18" height="14" rx="2"/><path d="M7 9v6M7 12h3M10 9v6M14 9v6h1.5a3 3 0 000-6z"/></svg>',
  mic: '<svg viewBox="0 0 24 24"><rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5 11a7 7 0 0014 0M12 18v3"/></svg>',
  plus: '<svg viewBox="0 0 24 24"><path d="M12 5v14M5 12h14"/></svg>',
  eye: '<svg viewBox="0 0 24 24"><path d="M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z"/><circle cx="12" cy="12" r="3"/></svg>',
  film: '<svg viewBox="0 0 24 24"><rect x="3" y="4" width="18" height="16" rx="2"/><path d="M7 4v16M17 4v16M3 9h4M3 15h4M17 9h4M17 15h4"/></svg>',
  vlc: '<svg viewBox="0 0 24 24"><path d="M12 3l7 17H5z"/><path d="M8 13h8"/></svg>',
  heart: '<svg viewBox="0 0 24 24"><path d="M12 20s-7.5-4.6-7.5-10A4.3 4.3 0 0112 7.4 4.3 4.3 0 0119.5 10c0 5.4-7.5 10-7.5 10z"/></svg>',
  bookmark: '<svg viewBox="0 0 24 24"><path d="M6.5 3.5h11v17L12 16.5l-5.5 4z"/></svg>',
  star: '<svg viewBox="0 0 24 24"><path d="M12 3.5l2.6 5.4 5.9.8-4.3 4.1 1 5.8L12 16.8l-5.2 2.8 1-5.8-4.3-4.1 5.9-.8z"/></svg>',
  bell: '<svg viewBox="0 0 24 24"><path d="M6 16.5V11a6 6 0 0112 0v5.5l1.5 2h-15zM10 20.5a2.2 2.2 0 004 0"/></svg>',
};

function ring(pct, state) {
  const C = 2 * Math.PI * 12;
  if (state === 'queued') return `<svg class="ring spin" viewBox="0 0 30 30"><circle class="bg" cx="15" cy="15" r="12"/><circle class="fg" cx="15" cy="15" r="12" stroke-dasharray="${C}" stroke-dashoffset="${C * 0.75}"/></svg>`;
  return `<svg class="ring" viewBox="0 0 30 30"><circle class="bg" cx="15" cy="15" r="12"/><circle class="fg" cx="15" cy="15" r="12" stroke-dasharray="${C}" stroke-dashoffset="${C * (1 - (pct || 0) / 100)}"/></svg><span class="pct">${state === 'paused' ? '❚❚' : ''}</span>`;
}

function dlIcon(d) {
  const s = (d && d.state) || 'none';
  if (s === 'downloaded') return `<span class="dl done" title="Downloaded">${ICON.check}</span>`;
  if (s === 'downloading' || s === 'queued' || s === 'paused') return `<span class="dl" title="${s} ${d.pct || 0}%">${ring(d.pct, s)}</span>`;
  if (s === 'error') return `<span class="dl err" title="${esc(d.error)}">${ICON.err}</span>`;
  return `<span class="dl" title="Download">${ICON.down}</span>`;
}

let toastTimer;
function toast(msg) {
  const t = $('#toast'); t.textContent = msg; t.hidden = false;
  clearTimeout(toastTimer); toastTimer = setTimeout(() => { t.hidden = true; }, 3000);
}

const actionSheet = $('#sheet');
let beforeSheet = null;
function sheet(html) {
  if (actionSheet.hidden) beforeSheet = document.activeElement;
  actionSheet.innerHTML = `<div class="sheet-chrome"><div class="grab"></div><button class="sheet-close" aria-label="Close dialog">${ICON.x}</button></div>${html}`;
  actionSheet.setAttribute('aria-label', actionSheet.querySelector('h3')?.textContent || 'Options');
  actionSheet.hidden = false;
  $('#sheet-backdrop').hidden = false;
  $('#app').inert = true;
  $('#navigation').inert = true;
  const closeButton = $('.sheet-close', actionSheet);
  closeButton.onclick = closeSheet;
  closeButton.focus({ preventScroll: true });
}
function closeSheet() {
  if (actionSheet.hidden) return;
  actionSheet.hidden = true;
  $('#sheet-backdrop').hidden = true;
  $('#app').inert = false;
  $('#navigation').inert = false;
  if (beforeSheet?.isConnected) beforeSheet.focus({ preventScroll: true });
  beforeSheet = null;
  const after = sheetClosed;
  sheetClosed = null;
  if (after && !location.hash.startsWith('#/title/')) after();
}
$('#sheet-backdrop').onclick = closeSheet;
actionSheet.addEventListener('keydown', (event) => {
  if (event.key === 'Escape') { event.preventDefault(); closeSheet(); return; }
  if (event.key !== 'Tab') return;
  const focusable = [...actionSheet.querySelectorAll('button:not(:disabled),a[href],select,input,textarea')]
    .filter((control) => control.getClientRects().length);
  const first = focusable[0], last = focusable.at(-1);
  if (event.shiftKey && document.activeElement === first) { event.preventDefault(); last?.focus(); }
  if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first?.focus(); }
});

function pageHeader(title, { brand = false, back = '', backLabel = 'Back', action = '', detail = '' } = {}) {
  return `<header class="top">
    ${back ? `<a class="back" href="${esc(back)}" aria-label="${esc(backLabel)}">${ICON.back}</a>` : ''}
    <div class="page-identity">${brand ? '<img class="header-logo" src="/icon-192.png" alt="AtlasMedia Player">' : ''}
      <div class="page-heading"><h1>${esc(title)}</h1>${detail ? `<p class="page-detail">${esc(detail)}</p>` : ''}</div>
    </div>${action ? `<div class="page-actions">${action}</div>` : ''}
  </header>`;
}

// ---------------------------------------------------------------- state
let LIB = null; // /api/library
let pollTimer = null;
let lastNoticeTime;
async function loadLibrary() {
  LIB = await api('/api/library');
  applyInterface(LIB.settings);
  const notice = LIB.notices?.[0];
  if (notice && lastNoticeTime !== undefined && notice.time > lastNoticeTime) toast(notice.text);
  lastNoticeTime = notice?.time ?? lastNoticeTime ?? 0;
  return LIB;
}
function progressOf(id) { return (LIB && LIB.progress && LIB.progress[id]) || null; }
function findLocal(id) {
  if (!LIB) return null;
  const [imdb, s, e] = id.split(':');
  const t = LIB.library.find((x) => x.id === imdb);
  if (!t) return null;
  if (s === undefined) return t.type === 'movie' ? { title: t, item: t } : null;
  const ep = (t.episodes || []).find((x) => x.season === +s && x.episode === +e);
  return ep ? { title: t, item: ep } : null;
}

// ---------------------------------------------------------------- router
const routes = [];
const route = (re, fn) => routes.push([re, fn]);
async function render() {
  clearInterval(pollTimer);
  CARD.clear();
  setAmbient(null);
  const h = location.hash.replace(/^#/, '') || '/home';
  document.body.classList.toggle('playing', h.startsWith('/play/'));
  const tab = h.split('/')[1];
  document.querySelectorAll('#tabs a').forEach((a) => {
    const activeTab = tab === 'title' || tab === 'person' ? (window.titleSource || 'search')
      : tab === 'calendar' ? 'home' : tab === 'setup' ? 'library' : ['sources', 'about', 'ai', 'diagnostics', 'remote-buttons'].includes(tab) ? 'settings' : tab === 'activity' ? 'downloads' : tab;
    a.classList.toggle('on', a.dataset.tab === activeTab);
    if (a.dataset.tab === activeTab) a.setAttribute('aria-current', 'page');
    else a.removeAttribute('aria-current');
  });
  for (const [re, fn] of routes) {
    const m = h.match(re);
    if (m) {
      try {
        await fn(...m.slice(1).map(decodeURIComponent));
      } catch (e) {
        if ((location.hash.slice(1) || '/home') === h) {
          $('#app').innerHTML = `${pageHeader('Unable to load page')}<div class="page"><p class="muted">${esc(e.message)}</p><button class="btn grey" id="retry-page">Try again</button></div>`;
          $('#retry-page').onclick = render;
        }
      }
      return;
    }
  }
  location.hash = '#/home';
}
let discoverSnapshot = null;
const discoverKey = 'nemesis.discover.origin';
function backFromDetails() {
  const saved = JSON.parse(sessionStorage.getItem(discoverKey) || 'null');
  if (saved && saved.title === location.hash) {
    if (history.state?.fromDiscover && history.length > 1) history.back();
    else location.replace('#/discover');
  } else if (history.length > 1) history.back();
  else location.replace('#/' + (window.titleSource || 'home'));
}
window.backFromDetails = backFromDetails;
let cameFrom = ''; // the page before this one
window.addEventListener('hashchange', async (event) => {
  const prev = new URL(event.oldURL).hash;
  cameFrom = prev;
  if (prev === '#/discover' && location.hash.startsWith('#/title/')) {
    sessionStorage.setItem(discoverKey, JSON.stringify({title:location.hash, filters:DISCOVER}));
    history.replaceState({...history.state, fromDiscover:true}, '');
    window.titleSource = 'discover';
  } else if (!['#/title/','#/person/','#/play/'].some(x=>location.hash.startsWith(x)) && location.hash !== '#/discover') {
    sessionStorage.removeItem(discoverKey);
    discoverSnapshot = null;
  }
  const destination = location.hash;
  navigation.close(null);
  closeSheet();
  window.scrollTo(0, 0);
  await render();
  if (location.hash === destination && (document.activeElement === document.body || document.activeElement.closest('#tabs'))) {
    if (history.state?.focus) navigation.restore($('#app'), history.state.focus, true);
    else (navigation.controls($('#app'))[0] || $('#menu-toggle')).focus({ preventScroll: true });
  }
});

// ---------------------------------------------------------------- Downloads tab
route(/^\/downloads$/, async () => {
  window.titleSource = 'downloads';
  await loadLibrary();
  if (location.hash !== '#/downloads') return;
  drawDownloads();
  pollTimer = setInterval(async () => { await loadLibrary(); if (location.hash === '#/downloads' && !$('#app').inert) drawDownloads(); }, 2000);
});

function drawDownloads() {
  const { library, jobs, disk, settings } = LIB;
  const active = jobs.filter((j) => ['downloading', 'queued', 'paused', 'error'].includes(j.status));
  const mine = library.reduce((n, t) => n + (t.size || 0), 0);
  let html = `${pageHeader('Downloads', { brand: true })}<div class="page">
    <div class="download-overview">${storageAvailable(disk)}<div class="row-actions download-actions">
      <a class="btn blue" href="#/activity">Download activity${active.length ? ` (${active.length})` : ''}</a>
      ${library.length ? '<button class="btn grey" id="watched-cleanup">Delete watched</button>' : ''}
    </div></div>`;
  if (APP && !settings.allFiles) html += `<button class="smart" style="width:100%;text-align:left;border:0" onclick="window.Android.requestStorage()">${ICON.err}<div style="flex:1"><b>Use a shared download folder</b><div class="muted small">Optional. Android’s file access setting lets you see downloads in My Files.</div></div>${ICON.chev}</button>`;
  if (!settings.hasSources) html += `<a class="smart" href="#/sources">${ICON.err}<div style="flex:1"><b>Set up downloads</b><div class="muted small">Add your AIOStreams link under Server &amp; sources.</div></div>${ICON.chev}</a>`;
  html += `<a class="smart" href="#/settings">${ICON.spark}<div style="flex:1"><b>Smart Downloads</b> <span class="muted small">${settings.smartDownloads ? 'ON' : 'OFF'}</span><div class="muted small">${settings.smartDownloads ? 'Finish an episode and the next one downloads automatically.' : 'Turn on to download the next episode automatically.'}</div></div>${ICON.chev}</a>`;

  if (active.length) {
    html += `<h2 class="section-title">Downloading</h2>`;
    for (const j of active) {
      const pct = j.total ? Math.floor((j.bytes / j.total) * 100) : 0;
      const st = j.status === 'error' ? `<span style="color:var(--error)">${esc(j.error || 'Failed')}</span>`
        : j.status === 'queued' ? (j.waiting || 'Waiting…') : j.status === 'paused' ? `Paused · ${pct}%`
          : `${pct}% · ${fmt(j.bytes)} of ${fmt(j.total)}${j.speed ? ` · ${fmt(j.speed)}/s` : ''}`;
      html += `<button class="item job-action" data-job="${esc(j.id)}" data-status="${j.status}"><div class="info"><div class="name">${esc(j.name)}</div><div class="muted small">${st}</div>${j.status !== 'error' ? `<div class="bar"><i style="width:${pct}%"></i></div>` : ''}</div>${dlIcon({ state: j.status === 'error' ? 'error' : j.status, pct, error: j.error })}</button>`;
    }
  }

  if (!library.length && !active.length) {
    html += `<div class="empty"><div class="big">${ICON.down}</div><h2>Movies and series you download appear here.</h2><p class="muted">Download with subtitles in your language and watch without internet.</p><a class="btn white" style="margin:20px auto 0;max-width:280px" href="#/search">Find something to download</a></div>`;
  } else if (library.length) {
    html += `<h2 class="section-title">On this device</h2>`;
    for (const t of library) {
      const img = t.background ? `/art/${t.id}/background.jpg` : t.poster ? `/art/${t.id}/poster.jpg` : '';
      if (t.type === 'movie') {
        const p = progressOf(t.id);
        html += `<div class="item"><a class="thumb" aria-label="Play ${esc(t.name)}" href="#/play/${t.id}">${img ? `<img src="${img}" alt="" loading="lazy">` : ''}<div class="play"><span>${ICON.play}</span></div>${p && p.dur ? `<div class="prog"><i style="width:${Math.min(100, (p.pos / p.dur) * 100)}%"></i></div>` : ''}</a>
          <a class="info" href="#/title/movie/${t.id}"><div class="name">${esc(t.name)}</div><div class="muted small">${t.runtime ? `${esc(t.runtime)} | ` : ''}${fmt(t.size)}</div>${t.subs.length ? `<div class="small" style="margin-top:4px"><span class="pill">CC ${esc([...new Set(t.subs.map((s) => s.code))].join(' · '))}</span>${t.subs[0].badge ? ` <span class="muted">${esc(t.subs[0].badge)}</span>` : ''}</div>` : ''}</a>
          <button class="dl done" aria-label="Download options for ${esc(t.name)}" data-local="${t.id}">${ICON.check}</button></div>`;
      } else {
        html += `<a class="item" href="#/title/series/${t.id}"><div class="thumb">${img ? `<img src="${img}" alt="" loading="lazy">` : ''}</div><div class="info"><div class="name">${esc(t.name)}</div><div class="muted small">${t.episodes.length} episode${t.episodes.length === 1 ? '' : 's'} | ${fmt(t.size)}</div></div><span class="chev">${ICON.chev}</span></a>`;
      }
    }
  }

  if (disk) {
    const used = Math.max(0, disk.total - disk.free - mine);
    html += `<div class="storage"><div class="track"><div class="used" style="width:${(used / disk.total) * 100}%"></div><div class="mine" style="width:${Math.max(0.5, (mine / disk.total) * 100)}%"></div></div>
      <div class="legend"><span><b style="background:#9a9a9a"></b>Used · ${fmt(used)}</span><span><b style="background:var(--blue)"></b>AtlasMedia Player · ${fmt(mine)}</span><span><b style="background:#444"></b>Free · ${fmt(disk.free)}</span></div></div>`;
  }
  if (library.length || active.length) html += `<a class="btn grey" style="margin-top:22px" href="#/search">Find more to download</a>`;
  html += `</div>`;
  const restore = navigation.remember($('#app'));
  $('#app').innerHTML = html;
  restore();

  const cleanup = $('#watched-cleanup');
  if (cleanup) cleanup.onclick = reviewWatchedDownloads;
  document.querySelectorAll('[data-job]').forEach((el) => {
    el.onclick = () => jobMenu(el.dataset.job, el.dataset.status, el.querySelector('.name').textContent);
  });
  document.querySelectorAll('[data-local]').forEach((el) => {
    el.onclick = (ev) => { ev.preventDefault(); localMenu(el.dataset.local); };
  });
}

function storageAvailable(disk) {
  return disk && Number.isFinite(disk.free)
    ? `<p class="storage-available"><strong>${fmt(disk.free)}</strong> available for downloads</p>`
    : '<p class="storage-available">Available storage could not be read</p>';
}

route(/^\/activity$/, async () => {
  $('#app').innerHTML = `${pageHeader('Download activity', { back: '#/downloads', backLabel: 'Back to Downloads' })}
    <div class="page"><div id="activity-storage"></div><section id="activity-notices" hidden><h2>${t('RECENT_NOTICES')}</h2><div></div></section><section><h2>Active</h2><div id="activity-active"></div></section><section><h2>Completed</h2><div id="activity-completed"></div></section></div>`;
  async function updateActivity() {
    try {
      const { jobs, disk, library, notices = [] } = await loadLibrary();
      if (location.hash !== '#/activity' || $('#app').inert) return;
      $('#activity-storage').innerHTML = storageAvailable(disk);
      const news = $('#activity-notices');
      news.hidden = !notices.length;
      $('div', news).innerHTML = notices.slice(0, 5).map((notice) => `<p class="storage-available">${esc(notice.text)}</p>`).join('');
      const completed = jobs.filter((job) => job.status === 'done').sort((a, b) => b.finishedAt - a.finishedAt);
      const active = jobs.filter((job) => ['queued', 'downloading', 'paused', 'error'].includes(job.status));
      const activeList = $('#activity-active');
      const activeRows = active.map((job) => {
        const pct = job.total > 0 ? Math.min(99, Math.floor(job.bytes / job.total * 100)) : null;
        const status = { queued: 'Queued', downloading: 'Downloading', paused: 'Paused', error: 'Failed' }[job.status];
        const size = job.total > 0 ? `${fmt(job.bytes)} of ${fmt(job.total)}` : job.bytes > 0 ? `${fmt(job.bytes)} transferred` : '';
        return `<button class="item activity-item" data-job="${esc(job.id)}" data-status="${job.status}"><span class="info">
          <strong class="name">${esc(job.name)}</strong><span class="muted small">${[status, pct === null ? '' : `${pct}%`, size, job.status === 'downloading' && job.speed ? `${fmt(job.speed)}/s` : ''].filter(Boolean).join(' · ')}</span>
          ${job.error ? `<span class="form-error small">${esc(job.error)}</span>` : ''}
          ${pct === null && job.status !== 'downloading' ? '' : `<progress aria-label="Download progress" max="100"${pct === null ? '' : ` value="${pct}"`}></progress>`}</span>${ICON.chev}</button>`;
      }).join('') || '<p class="muted">No active downloads.</p>';
      const focusedJob = document.activeElement?.dataset.job;
      if (activeList.dataset.rows !== activeRows) {
        activeList.dataset.rows = activeRows;
        activeList.innerHTML = activeRows;
        if (focusedJob) [...activeList.querySelectorAll('[data-job]')].find((row) => row.dataset.job === focusedJob)?.focus();
      }
      activeList.onclick = (event) => {
        const row = event.target.closest('[data-job]');
        if (row) jobMenu(row.dataset.job, row.dataset.status, row.querySelector('.name').textContent);
      };
      const saved = new Set(library.flatMap((title) => title.type === 'movie'
        ? [title.id] : title.episodes.map((ep) => `${title.id}:${ep.season}:${ep.episode}`)));
      $('#activity-completed').innerHTML = completed.map((job) => `<div class="item"><span class="info"><strong class="name">${esc(job.name)}</strong><span class="muted small">100% · ${fmt(job.bytes)}${saved.has(job.mediaId) ? '' : ' · File removed'}</span></span><span class="pill seen">Complete</span></div>`).join('')
        || '<p class="muted">Completed downloads will appear here.</p>';
    } catch (error) {
      if (location.hash === '#/activity' && !$('#activity-active').textContent) $('#activity-active').textContent = error.message;
    }
  }
  pollTimer = setInterval(updateActivity, 2000);
  await updateActivity();
});

async function reviewWatchedDownloads() {
  sheet('<h3>Delete watched downloads</h3><p class="sheet-copy muted">Checking watch history…</p>');
  const panel = $('#sheet');
  const preview = panel.lastElementChild;
  try {
    const { items } = await api('/api/library/watched-downloads');
    if (panel.hidden || panel.lastElementChild !== preview) return;
    if (!items.length) {
      sheet('<h3>No watched downloads</h3><p class="sheet-copy muted">Finished movies and episodes appear here when their watch status is known.</p>');
      return;
    }
    const total = items.reduce((sum, item) => sum + item.bytes, 0);
    const label = `Delete ${items.length} watched download${items.length === 1 ? '' : 's'} · ${fmt(total)}`;
    sheet(`<h3>Delete watched downloads?</h3><p class="sheet-copy muted">This removes offline files from this device. Your watch history stays saved.</p>
      <ul class="cleanup-list">${items.map((item) => `<li>${esc(item.name)} <span class="muted">· ${fmt(item.bytes)}</span></li>`).join('')}</ul>
      <button class="opt" id="confirm-watched-delete">${ICON.trash}<span>${label}</span></button>`);
    $('#confirm-watched-delete').onclick = async (event) => {
      const button = event.currentTarget;
      button.disabled = true;
      try {
        const result = await api('/api/library/delete-watched', { ids: items.map((item) => item.id) });
        closeSheet();
        SLIB = null;
        toast(`Deleted ${result.deleted}${result.skipped ? ` · ${result.skipped} skipped` : ''}`);
        if (location.hash === '#/downloads') render();
      } catch (error) {
        button.disabled = false;
        toast(error.message);
      }
    };
  } catch (error) {
    if (!panel.hidden && panel.lastElementChild === preview) {
      sheet(`<h3>Couldn’t check watch history</h3><p class="sheet-copy muted">${esc(error.message)}</p>`);
    }
  }
}

function jobMenu(id, status, name) {
  const job = LIB?.jobs.find((item) => item.id === id);
  const opts = [];
  if (status === 'downloading' || status === 'queued') opts.push(['pause', ICON.pause, 'Pause download']);
  if (status === 'paused') opts.push(['resume', ICON.down, 'Resume download']);
  if (status === 'error') {
    opts.push(['resume', ICON.down, 'Try again']);
    if (job?.mediaId) opts.push(['choose', ICON.hd, 'Choose another stream']);
  }
  opts.push(['cancel', ICON.x, 'Cancel download']);
  sheet(`<h3>${esc(name)}</h3>${opts.map(([a, i, t]) => `<button class="opt" data-a="${a}">${i}<span>${t}</span></button>`).join('')}`);
  document.querySelectorAll('#sheet [data-a]').forEach((b) => {
    b.onclick = async () => {
      closeSheet();
      if (b.dataset.a === 'choose') {
        return pickStream(job.type, job.mediaId, { type: job.type, id: job.mediaId.split(':')[0] });
      }
      try { await api(`/api/jobs/${id}/${b.dataset.a}`, {}); render(); } catch (e) { toast(e.message); }
    };
  });
}

function subLine(subs) {
  if (!subs || !subs.length) return 'No subtitles yet — search again';
  return `${subs.length} file${subs.length === 1 ? '' : 's'}${subs[0].badge ? ` · ${subs[0].badge}` : ''} · match to this file & fix timing`;
}
function subList(subs) {
  if (!subs || subs.length < 1) return '';
  const cls = (s) => ({ ok: 'good', embedded: 'good', synced: 'fixed', fps: 'fixed', lengthok: 'meh', unverified: 'meh', rejected: 'bad' }[s.sync] || 'meh');
  return `<div class="sublist">${subs.map((s, i) => `<div class="subrow"><span class="pill">${esc(s.code)}${i ? ` ${i + 1}` : ''}</span><span class="badge ${cls(s)}" title="${esc(s.note || '')}">${esc(s.badge || 'Not checked')}</span></div>`).join('')}</div>`;
}

function localMenu(id) {
  const f = findLocal(id);
  if (!f) return;
  const name = f.item.episode ? `${f.title.name} · ${code(f.item.season, f.item.episode)}` : f.title.name;
  sheet(`<h3>${esc(name)}</h3>
    <button class="opt" data-a="play">${ICON.play}<span>Play</span></button>
    ${APP ? `<button class="opt" data-a="open-with">${ICON.play}<span>Open with…</span></button>` : `<button class="opt" data-a="vlc">${ICON.vlc}<span>Open in VLC<span class="sub">For formats the built-in player can't play</span></span></button>`}
    <button class="opt" data-a="subs">${ICON.cc}<span>Check subtitles<span class="sub">${esc(subLine(f.item.subs))}</span></span></button>
    <button class="opt" data-a="audiosync">${ICON.cc}<span>Sync subtitles with the audio<span class="sub">Listens to the speech and fixes the timing</span></span></button>
    <button class="opt" data-a="ai">${ICON.cc}<span>${t('RETRY_SUBTITLE_TRANSLATION')}<span class="sub">${t('RETRY_SUBTITLE_TRANSLATION_DESC')}</span></span></button>
    ${APP && window.Android.exportSubtitleForClaude ? `<button class="opt" data-a="claude">${ICON.cc}<span>${t('CLAUDE_SUBTITLES')}</span></button>` : ''}
    ${subList(f.item.subs)}
    <button class="opt" data-a="del" style="color:#ff6b6b">${ICON.trash}<span>Delete download<span class="sub">${fmt(f.item.size)}</span></span></button>`);
  document.querySelectorAll('#sheet [data-a]').forEach((b) => {
    b.onclick = async () => {
      if (b.dataset.a === 'claude') return claudeSubtitleSheet(id, name);
      closeSheet();
      if (b.dataset.a === 'play') location.hash = `#/play/${id}`;
      if (b.dataset.a === 'open-with') { showTitleBehindPlayer(null, id); window.Android.choosePlayer(id); }
      if (b.dataset.a === 'vlc') location.href = vlcIntent(f.item);
      if (b.dataset.a === 'subs') {
        try { await api('/api/library/subsync', { mediaId: id }); toast('Checking subtitles — this takes a minute'); } catch (e) { toast(e.message); }
      }
      if (b.dataset.a === 'audiosync') {
        try { await api('/api/library/subsync', { mediaId: id, audio: true }); toast('Listening to the audio — this takes a few minutes'); } catch (e) { toast(e.message); }
      }
      if (b.dataset.a === 'ai') {
        try { await api('/api/library/ai-subs', { mediaId: id }); toast(t('SUBTITLE_RETRY_STARTED')); } catch (e) { toast(e.message); }
      }
      if (b.dataset.a === 'del') {
        try { await api('/api/library/delete', { mediaId: id }); toast('Download deleted'); render(); } catch (e) { toast(e.message); }
      }
    };
  });
}

function claudeSubtitleSheet(id, name) {
  sheet(`<h3>${t('CLAUDE_SUBTITLES')}</h3>
    <div class="sheet-copy"><strong>${esc(name)}</strong><p class="muted small">${t('CLAUDE_SUBTITLES_DESC')}</p></div>
    <button class="opt" data-claude="export">${ICON.down}<span>${t('CLAUDE_EXPORT')}</span></button>
    <button class="opt" data-claude="import">${ICON.cc}<span>${t('CLAUDE_IMPORT')}</span></button>
    <button class="opt" data-claude="paste">${ICON.cc}<span>${t('CLAUDE_PASTE')}</span></button>`);
  $('[data-claude="export"]', actionSheet).onclick = () => window.Android.exportSubtitleForClaude(id);
  $('[data-claude="import"]', actionSheet).onclick = () => { closeSheet(); window.Android.importSubtitleFromClaude(id, false); };
  $('[data-claude="paste"]', actionSheet).onclick = () => { closeSheet(); window.Android.importSubtitleFromClaude(id, true); };
}

function vlcIntent(item) {
  const host = location.host;
  const sub = item.subs && item.subs[0] ? `;S.subtitles_location=${encodeURIComponent(`${location.origin}${mediaUrl(item.subs[0].path)}`)}` : '';
  return `intent://${host}${mediaUrl(item.path)}#Intent;scheme=http;type=video/*;package=org.videolan.vlc${sub};end`;
}

// ---------------------------------------------------------------- Home and release calendar
route(/^\/home$/, async () => {
  window.titleSource = 'home';
  $('#app').innerHTML = `${pageHeader(t('NAV_HOME'), { brand: true, action: `<button class="header-action icon-only bell" id="notif-bell" hidden aria-label="Notifications" title="New episodes">${ICON.bell}</button><a class="header-action" href="#/calendar" aria-label="Release calendar" title="Release calendar">${ICON.calendar}<span>Calendar</span></a>` })}
    <div class="page"><div id="home-feature"></div><div id="home-continue"></div><div id="home-picks"></div><div id="home-watchlist"></div><section class="home-discover"><div class="section-heading">
      <h2>Discover</h2><a class="inline-action" href="#/discover">Explore catalogs${ICON.chev}</a>
    </div><div id="home-rows"><p class="muted">Loading titles…</p></div></section></div>`;
  $('#notif-bell').onclick = notificationsSheet;
  void explore.refresh(); // Never hold up Continue Watching or Discover for AI.
  await fillHome();
});

// Runs once when Home opens and again when the server reports a change. A section is rebuilt only when its own data
// is different, so the page doesn't blink and the focused poster stays focused.
function homeSection(box, data, build) {
  const sig = JSON.stringify(data);
  if (!box?.isConnected || box.dataSig === sig) return;
  box.dataSig = sig;
  const restore = navigation.remember($('#app'));
  box.innerHTML = build();
  restore();
}
async function fillHome() {
  const feature = $('#home-feature');
  const continuation = $('#home-continue');
  const watchlist = $('#home-watchlist');
  const discovery = $('#home-rows');
  if (!discovery) return;
  await Promise.all([
    Promise.resolve(LIB?.settings).then((cfg) => {
      if (!cfg?.signedIn) return;
      paintBell();
      return api('/api/server/watchlist').then(({ items }) => {
        const titles = items.filter((i) => i.imdbId && (i.mediaType === 'movie' || i.mediaType === 'series'))
          .map((i) => ({ id: i.imdbId, type: i.mediaType, name: i.title || '', poster: i.poster || `/art/${i.imdbId}/poster.jpg` }));
        homeSection(watchlist, titles, () => (titles.length ? shelf('Your Watchlist', titles.map(tile).join(''), 'h2') : ''));
      });
    }).catch(() => {}),
    api('/api/continue').then(({ items }) => {
      homeSection(continuation, items, () => (items.length ? shelf(t('CONTINUE_WATCHING'), items.map(contCard).join(''), 'h2') : ''));
    }).catch(() => {}),
    api('/api/discover').then(({ rows }) => {
      const featuredRow = rows.find(row => row.items[0]?.background);
      if (featuredRow) homeSection(feature, [featuredRow.title, featuredRow.items[0]], () => {
        const title = featuredRow.items[0];
        setAmbient(title.background);
        return `<article class="home-feature">
          <img src="${esc(title.background)}" alt="" onerror="this.remove()">
          <div class="feature-copy"><span class="feature-meta">${esc([featuredRow.title, title.year].filter(Boolean).join(' · '))}</span>
            <h2>${esc(title.name)}</h2>${title.description ? `<p>${esc(title.description)}</p>` : ''}
            <a class="btn white" href="#/title/${esc(title.type)}/${esc(title.id)}" data-card="${registerCard(`feature:${title.type}/${title.id}`, title)}">View ${title.type === 'series' ? 'series' : 'movie'}${ICON.chev}</a>
          </div></article>`;
      });
      homeSection(discovery, rows, () => (rows.length ? rows.map((row) =>
        shelf(row.title, row.items.map(tile).join(''))).join('')
        : '<p class="muted">No discovery titles are available right now.</p>'));
    }).catch(() => {
      if (discovery.isConnected && !discovery.dataSig) discovery.innerHTML = '<p class="muted">Discovery needs internet. Your saved files are under Downloads.</p>';
    })
  ]);
}
route(/^\/calendar$/, async () => {
  window.titleSource = 'home';
  $('#app').innerHTML = `${pageHeader('Release calendar', { back: '#/home', action: `<a class="header-action" href="#/settings" aria-label="Episode notification settings" title="Episode notification settings">${ICON.settings}</a>` })}
    <div class="page"><div id="calendar-body"><p class="muted">Checking saved series…</p></div></div>`;
  const box = $('#calendar-body');
  try {
    const cfg = await api('/api/config');
    if (!box.isConnected) return;
    if (!cfg.signedIn) {
      box.innerHTML = '<p>Pair with your AtlasMedia Server to see upcoming episodes from saved series.</p><a class="btn blue" href="#/setup">Connect server</a>';
      return;
    }
    const { items } = await api('/api/calendar');
    if (!box.isConnected) return;
    const date = new Intl.DateTimeFormat(undefined, { weekday: 'short', month: 'short', day: 'numeric', year: 'numeric' });
    const groups = new Map();
    for (const item of items) {
      const day = date.format(item.release);
      if (!groups.has(day)) groups.set(day, []);
      groups.get(day).push(item);
    }
    box.innerHTML = ([...groups].map(([day, episodes]) => `<section><h2>${esc(day)}</h2>${episodes.map((episode) =>
        `<a class="item calendar-entry" href="#/title/series/${esc(episode.showId)}"><span class="info"><strong>${esc(episode.show)}</strong><br><span class="muted">${esc(episode.code)} · ${esc(episode.title)}</span></span>${ICON.chev}</a>`).join('')}</section>`).join('')
       || '<p class="muted">No scheduled releases found for your saved series.</p>');
  } catch (error) {
    if (box.isConnected) box.textContent = error.message;
  }
});

async function changeLibrary(id, type, action, extra = {}) {
  try {
    await api('/api/library/item', { id, type, action, ...extra });
    SLIB = null;
    forceLibraryRefresh = true;
    closeSheet();
    toast({ add: 'Added to My Library', remove: 'Removed from My Library', watched: 'Marked watched',
      unwatched: 'Marked unwatched', dismiss: 'Removed from Continue Watching',
      'season-watched': 'Season marked watched', 'season-unwatched': 'Season marked unwatched' }[action]);
    render();
  } catch (error) { toast(error.message); }
}

function showStreamPicker({ heading, streams, audioPolicy, disk, choose, rules }) {
  const resolutions = [...new Set(streams.map((stream) => stream.res).filter(Boolean))];
  const languages = [...new Set(streams.flatMap((stream) => stream.audio || []))].sort();
  sheet(`<h3>${esc(heading)}</h3>
    <div class="sheet-copy">${streamRulesNote(rules)}${disk ? storageAvailable(disk) : ''}${audioPolicy ? `<p class="muted small">Audio preference: ${esc(audioPolicy)}. Unlabeled tracks are checked when available.</p>` : ''}</div>
    <div class="stream-filters filter-bar">
      ${filterSelect('stream-resolution', 'Resolution', [['', 'Any'], ...resolutions.map((res) => [res, res])], '')}
      ${filterSelect('stream-audio', 'Audio', [['', 'Any match'], ...languages.map((lang) => [lang, lang]), ['unknown', 'Unlabeled']], '')}
      ${filterSelect('stream-hdr', 'Dynamic range', [['', 'Any'], ['hdr', 'HDR'], ['dv', 'Dolby Vision'], ['unmarked', 'No HDR label']], '')}
      ${filterSelect('stream-size', 'Maximum size', [['', 'Any'], ...[2, 5, 10, 20, 50].map((size) => [size, `${size} GB`])], '')}
      <label class="filter-field"><span>Include keywords</span><input id="stream-include" type="search" placeholder="e.g. WEB-DL, HEVC"></label>
      <label class="filter-field"><span>Exclude keywords</span><input id="stream-exclude" type="search" placeholder="e.g. REMUX, DTS"></label>
    </div>
    <p class="sheet-copy muted small" id="stream-count" aria-live="polite"></p>
    <div id="stream-results"></div>`);
  const results = $('#stream-results');
  const terms = (id) => $(id).value.toLowerCase().split(',').map((term) => term.trim()).filter(Boolean);
  function filter() {
    const resolution = $('#stream-resolution').value;
    const audio = $('#stream-audio').value;
    const hdr = $('#stream-hdr').value;
    const maxBytes = Number($('#stream-size').value) * 1024 ** 3;
    const include = terms('#stream-include');
    const exclude = terms('#stream-exclude');
    const matches = streams.filter((stream) => {
      const label = [stream.label, stream.title, stream.name, stream.source].filter(Boolean).join(' ').toLowerCase();
      return (!resolution || stream.res === resolution)
        && (!audio || (audio === 'unknown' ? !stream.audio?.length : stream.audio?.includes(audio)))
        && (!hdr || (hdr === 'dv' ? stream.dolbyVision : hdr === 'hdr' ? stream.hdr : !stream.hdr))
        && (!maxBytes || (stream.size > 0 && stream.size <= maxBytes))
        && include.every((term) => label.includes(term)) && exclude.every((term) => !label.includes(term));
    });
    $('#stream-count').textContent = matches.length === 1 ? '1 stream' : `${matches.length} streams`;
    results.innerHTML = matches.length ? matches.map((stream) => `<button class="opt" data-stream-id="${esc(stream.cid)}">${ICON.play}
      <span><b>${esc(stream.res || 'Unknown resolution')}</b>${stream.size ? ` · ${fmt(stream.size)}` : ''}
      ${stream.sourceType ? ` · ${esc(stream.sourceType)}` : ''}${stream.dolbyVision ? ' · Dolby Vision' : stream.hdr ? ' · HDR' : ''}${stream.hevc ? ' · HEVC' : ''}
      ${stream.recommended ? '<span class="rec">RECOMMENDED</span>' : ''}
      ${stream.ruleBlocked ? `<span class="sub rule-broken">Breaks a stream rule: ${esc(stream.ruleBlocked)}</span>` : ''}
      ${stream.subFit ? `<span class="sub subfit">✓ ${esc(stream.subFit)}</span>` : ''}
      <span class="sub">${esc(stream.source)} · ${stream.audio?.length ? `${stream.audioConfirmed ? 'Audio' : 'Language hints'}: ${esc(stream.audio.join(', '))}` : 'Audio unlabeled'}</span>
      <span class="sub">${esc((stream.title || stream.name || '').split('\n')[0])}</span></span></button>`).join('')
      : '<p class="sheet-copy">No streams match these filters.</p><button class="opt" id="reset-stream-filters">Clear filters</button>';
  }
  $('.stream-filters', actionSheet).addEventListener('input', filter);
  results.addEventListener('click', (event) => {
    const selected = event.target.closest('[data-stream-id]');
    if (selected) {
      closeSheet();
      choose(selected.dataset.streamId);
    } else if (event.target.closest('#reset-stream-filters')) {
      $('.stream-filters', actionSheet).querySelectorAll('input, select').forEach((field) => { field.value = ''; });
      filter();
      $('#stream-resolution').focus();
    }
  });
  filter();
}

function prefetchStreams(type, id) { if (id) api(`/api/prefetch/${type}/${id}`).catch(() => {}); }

async function playOnline(type, id, pick = false) {
  const page = location.hash;
  sheet('<h3>Play now</h3><p class="sheet-copy muted">Finding online streams…</p>');
  const loading = $('#sheet').lastElementChild;
  const current = () => location.hash === page && !$('#sheet').hidden && $('#sheet').lastElementChild === loading;
  try {
    const endpoint = `/api/streams/${type}/${id}?online=1${pick ? '' : '&fast=1'}`;
    const { streams, errors, audioPolicy, rules } = await api(endpoint);
    if (!current()) return;
    const permitted = streams.filter((stream) => !['movie', 'series'].includes(type) || stream.audioAllowed !== false);
    if (!permitted.length) {
      const reason = streams.length ? `No streams list ${audioPolicy || 'your preferred'} audio. You can change your audio preference in Settings.`
        : errors.join(' · ') || 'Your sources returned no compatible links.';
      sheet(`<h3>No playable streams</h3><p class="sheet-copy muted">${esc(reason)}</p>`);
      return;
    }
    const choose = (cid) => { showTitleBehindPlayer(type, id); window.Android.playOnline(id, cid); };
    const recommended = permitted.find((stream) => stream.recommended);
    if (pick || !recommended || rules?.relaxed) showStreamPicker({ heading: 'Choose a stream', streams: permitted, audioPolicy, rules, choose });
    else {
      closeSheet();
      choose(recommended.cid);
    }
  } catch (error) {
    if (current()) sheet(`<h3>Couldn’t load streams</h3><p class="sheet-copy muted">${esc(error.message)}</p>`);
  }
}

// ---------------------------------------------------------------- Discover
// Two strips, one job each: the first picks what to browse (movies or series, then a catalog), the second narrows it
// (genre, year, rating, sort, instant only). Every control is a plain button in a horizontal strip, so the remote moves
// left/right through a strip and up/down between strips without opening anything; a filter opens a short list in the
// sheet. Only the filters the chosen catalog supports are shown.
// Instant: titles are checked against your stream providers for a link cached by your debrid service. Niche catalogs
// (Greek, factual TV) show only instant titles by default; elsewhere the posters are marked.
const DISCOVER = { type: 'movie', catalog: 'top', filter: '', genre: '', years: '', minRating: '', sort: 'match', instant: null,
  hideWatched: true, mood: '', time: '', seasons: '', completion: '', more: false };
const DISCOVER_RATINGS = [['', 'Any'], ['6', '6+'], ['7', '7+'], ['8', '8+']];
const DISCOVER_SORTS = [['match', 'Best match'], ['', 'Popular'], ['rating', 'Highest rated'], ['newest', 'Newest'], ['oldest', 'Oldest']];
const discoverYears = () => [['', 'Any'], ...Array.from({ length: 5 }, (_, i) => {
  const year = new Date().getFullYear() - i;
  return ['y' + year, String(year)];
}), ['2020', '2020s'], ['2010', '2010s'], ['2000', '2000s'], ['1990', '1990s'], ['1980', '1980s'], ['old', 'Before 1980']];
// Moods are groups of genres; titles without genre information never match one.
const DISCOVER_MOODS = [['', 'Any'], ['light', 'Light'], ['exciting', 'Exciting'], ['thoughtful', 'Thoughtful'], ['dark', 'Dark'], ['romantic', 'Romantic']];
const MOOD_GENRES = { light: ['comedy', 'family', 'animation'], exciting: ['action', 'adventure', 'thriller'],
  thoughtful: ['drama', 'history', 'documentary', 'biography'], dark: ['crime', 'horror', 'mystery', 'thriller'], romantic: ['romance'] };
const DISCOVER_TIMES = {
  movie: [['', 'Any'], ['short', 'Up to 100 min'], ['medium', '101–130 min'], ['long', 'Over 130 min']],
  series: [['', 'Any'], ['short', 'Up to 30 min'], ['medium', '31–45 min'], ['long', 'Over 45 min']],
};
const TIME_LIMITS = { movie: [100, 130], series: [30, 45] };
const DISCOVER_SEASONS = [['', 'Any'], ['1', '1 season'], ['few', '2–3 seasons'], ['many', '4+ seasons']];
const DISCOVER_COMPLETION = [['', 'Any'], ['ended', 'Ended'], ['ongoing', 'Ongoing']];
const LOCAL_FILTERS = ['mood', 'time', 'seasons', 'completion'];

// Whether a title passes one of the filters applied on this device: true, false, or null when its data is missing.
function discoverPasses(item, key, value) {
  if (!value) return true;
  if (key === 'mood') {
    const genres = (item.genres || []).join('&').toLowerCase().split('&').map((g) => g.trim()).filter(Boolean);
    return genres.length ? genres.some((g) => MOOD_GENRES[value]?.includes(g)) : null;
  }
  if (key === 'time') {
    const [low, high] = TIME_LIMITS[item.type] || TIME_LIMITS.movie;
    if (!item.runtime) return null;
    return value === 'short' ? item.runtime <= low : value === 'long' ? item.runtime > high : item.runtime > low && item.runtime <= high;
  }
  if (key === 'seasons') {
    if (!item.seasons) return null;
    return value === '1' ? item.seasons === 1 : value === 'few' ? item.seasons >= 2 && item.seasons <= 3 : item.seasons >= 4;
  }
  return item.completion ? item.completion === value : null;
}

// Best match first within each loaded page, so titles already on screen never move when the next page arrives.
const bestMatch = (list) => list.slice().sort((a, b) => (a.batch || 0) - (b.batch || 0) || (b.score || 0) - (a.score || 0));

const INSTANT = new Map(); // "type:id" → true | false | 'unknown', for this app session (the device keeps verdicts for days)
const instantKey = (m) => `${m.type}:${m.id}`;

route(/^\/discover$/, async () => {
  window.titleSource = 'discover';
  const origin = JSON.parse(sessionStorage.getItem(discoverKey) || 'null');
  const saved = discoverSnapshot;
  discoverSnapshot = null;
  if (origin) Object.assign(DISCOVER, origin.filters);
  sessionStorage.removeItem(discoverKey);
  $('#app').innerHTML = `${pageHeader('Discover', { brand: true, action: `<a class="header-action" href="#/categories" aria-label="Manage categories">Categories</a>` })}<div class="page"><div id="discover-filters"></div><div id="discover-results" aria-live="polite"><p class="muted">Loading catalogs…</p></div></div>`;
  const controls = $('#discover-filters');
  const box = $('#discover-results');
  let catalogs;
  try {
    ({ catalogs } = await api('/api/discover/filters'));
  } catch (error) {
    box.innerHTML = `<p class="form-error">${esc(error.message)}</p><button class="btn grey" id="retry-catalogs">Try again</button>`;
    $('#retry-catalogs', box)?.addEventListener('click', render);
    return;
  }
  if (!controls.isConnected) return;
  if (!Array.isArray(catalogs) || !catalogs.length) {
    box.textContent = 'No movie or series catalogs are available.';
    return;
  }
  if (!catalogs.some(entry => entry.type === DISCOVER.type)) DISCOVER.type = catalogs[0].type;
  let request = 0;      // changes whenever the catalog or a server-side filter changes
  let results = [];     // titles loaded so far, in catalog order
  let offset = 0;       // next page, or null at the end
  let loading = false;
  let checking = 0;     // request whose instant check is running
  let providers = true; // false when no stream provider is set up
  let autoMore = null;  // watches the Load more button for endless results
  let autoLoads = 0;    // pages fetched automatically to fill a narrowed grid
  let history = '';     // 'ok', 'none' (nothing finished yet) or 'signedOut'

  const current = () => catalogs.find(entry => entry.type === DISCOVER.type && entry.id === DISCOVER.catalog);
  const instantOn = () => DISCOVER.instant ?? Boolean(current()?.instantDefault);
  const optionLabel = (options, value) => (options.find(([key]) => key === value) || options[0])[1];

  function normalize() {
    const available = catalogs.filter(entry => entry.type === DISCOVER.type);
    const catalog = available.find(entry => entry.id === DISCOVER.catalog) || available[0];
    DISCOVER.catalog = catalog.id;
    if (!catalog.options.includes(DISCOVER.filter)) DISCOVER.filter = catalog.required ? catalog.options[0] || '' : '';
    if (!(catalog.genres || []).includes(DISCOVER.genre)) DISCOVER.genre = '';
    if (catalog.years === false) DISCOVER.years = '';
    if (DISCOVER.type !== 'series') Object.assign(DISCOVER, { seasons: '', completion: '' });
    return { available, catalog };
  }

  function filterDefs(catalog) {
    const defs = [];
    if (catalog.options.length) {
      defs.push({ key: 'filter', title: catalog.filterLabel || 'Category', options: catalog.options.map(option => [option, option]), fixed: true });
    }
    if (catalog.genres?.length) defs.push({ key: 'genre', title: 'Genre', options: [['', 'All'], ...catalog.genres.map(genre => [genre, genre])] });
    if (catalog.years !== false) defs.push({ key: 'years', title: 'Year', options: discoverYears() });
    defs.push({ key: 'minRating', title: 'Rating', options: DISCOVER_RATINGS });
    defs.push({ key: 'mood', title: 'Mood', options: DISCOVER_MOODS });
    defs.push({ key: 'time', title: DISCOVER.type === 'series' ? 'Episode length' : 'Time', options: DISCOVER_TIMES[DISCOVER.type] || DISCOVER_TIMES.movie });
    if (DISCOVER.type === 'series') {
      defs.push({ key: 'seasons', title: 'Seasons', options: DISCOVER_SEASONS, advanced: true });
      defs.push({ key: 'completion', title: 'Completion', options: DISCOVER_COMPLETION, advanced: true });
    }
    defs.push({ key: 'sort', title: 'Sort', options: DISCOVER_SORTS, initial: 'match' });
    return defs;
  }
  const activeFilters = (catalog) => filterDefs(catalog).filter(def => !def.fixed && DISCOVER[def.key] !== (def.initial || ''));

  function drawFilters() {
    const { available, catalog } = normalize();
    const groups = [
      ['', available.filter(entry => !entry.service && !entry.group)],
      ['Categories', available.filter(entry => entry.group === 'categories')],
      ['My categories', available.filter(entry => entry.group === 'my-categories')],
      ['Services', available.filter(entry => entry.service)],
    ].filter(([, list]) => list.length);
    const catalogChip = (entry) => `<button type="button" class="chip" data-discover-catalog="${esc(entry.id)}"
      aria-pressed="${entry.id === catalog.id}">${esc(entry.name)}</button>`;
    const pill = (def) => {
      const on = !def.fixed && DISCOVER[def.key] !== (def.initial || '');
      return `<button type="button" class="chip filter-pill${on ? ' on' : ''}" data-filter="${def.key}" aria-haspopup="dialog"><span class="pill-k">${esc(def.title)}</span><b>${esc(optionLabel(def.options, DISCOVER[def.key]))}</b><span class="pill-caret" aria-hidden="true">▾</span></button>`;
    };
    const instant = instantOn();
    controls.innerHTML = `<section class="discover-bar" aria-label="Catalogs and filters">
      <div class="discover-line">
        <div class="catalog-media" role="group" aria-label="Media type">
          ${[['movie', 'Movies'], ['series', 'Series']].filter(([type]) => catalogs.some(entry => entry.type === type))
            .map(([type, label]) => `<button type="button" data-discover-type="${type}" aria-pressed="${type === DISCOVER.type}">${label}</button>`).join('')}
        </div>
        <div class="chips catalog-strip" role="group" aria-label="Catalog">
          ${groups.map(([name, list]) => `${name ? `<span class="chip-group" aria-hidden="true">${esc(name)}</span>` : ''}${list.map(catalogChip).join('')}`).join('')}
        </div>
      </div>
      <div class="chips filter-strip" role="group" aria-label="Filters">
        ${filterDefs(catalog).filter(def => !def.advanced || DISCOVER.more).map(pill).join('')}
        ${DISCOVER.type === 'series' ? `<button type="button" class="chip" data-more aria-expanded="${DISCOVER.more}">${DISCOVER.more ? 'Fewer filters' : 'More filters'}</button>` : ''}
        <button type="button" class="chip watched-pill${DISCOVER.hideWatched ? ' on' : ''}" data-watched aria-pressed="${DISCOVER.hideWatched}">Hide watched</button>
        <button type="button" class="chip instant-pill${instant ? ' on' : ''}" data-instant aria-pressed="${instant}"><span aria-hidden="true">⚡</span> Instant only</button>
        ${activeFilters(catalog).length ? '<button type="button" class="chip clear-pill" data-clear>Clear filters</button>' : ''}
      </div>
      ${available.some(entry => entry.id === 'tmdb.trending') ? '' : '<p class="catalog-setup">Add TMDB in <a href="#/sources">Account &amp; sources</a> for more catalogs, genres and sorting.</p>'}
    </section>`;
  }

  // Redraw the strips, keep focus on the same control, then reload or just redraw the grid.
  function refresh(focusSelector, reload = true) {
    drawFilters();
    const target = controls.querySelector(focusSelector);
    if (target) {
      target.focus({ preventScroll: true });
      // Scroll once translated labels have their final width, so the chosen chip is fully in view.
      requestAnimationFrame(() => { if (document.activeElement === target) navigation.focus(target); });
    }
    if (reload) loadPage(true); else drawResults();
  }

  function openFilter(key) {
    const def = filterDefs(current()).find(entry => entry.key === key);
    if (!def) return;
    sheetClosed = null;
    sheet(`<h3>${esc(def.title)}</h3><div class="filter-options">${def.options.map(([value, name]) => {
      const chosen = value === DISCOVER[key];
      return `<button class="opt" data-value="${esc(value)}" aria-pressed="${chosen}">${chosen ? ICON.ok : '<span class="opt-gap"></span>'}<span>${esc(name)}</span></button>`;
    }).join('')}</div>`);
    const chosen = $('#sheet .opt[aria-pressed="true"]') || $('#sheet .opt');
    if (chosen) navigation.focus(chosen);
    document.querySelectorAll('#sheet .filter-options .opt').forEach(option => {
      option.onclick = () => {
        const value = option.dataset.value;
        closeSheet();
        const selector = `[data-filter="${key}"]`;
        if (value === DISCOVER[key]) { const pill = controls.querySelector(selector); if (pill) navigation.focus(pill); return; }
        const previous = DISCOVER[key];
        DISCOVER[key] = value;
        autoLoads = 0;
        // Filters and sorts applied by the app reuse what is loaded; season counts have to be asked for.
        const sameOrder = key === 'sort' && (!current().serverSort || [previous, value].every(sort => sort === 'match' || sort === ''));
        const local = sameOrder || (LOCAL_FILTERS.includes(key) && !(key === 'seasons' && value && !previous));
        refresh(selector, !local);
        if (local) checkInstant(request);
      };
    });
  }

  controls.onclick = (event) => {
    const button = event.target.closest('button');
    if (!button || !controls.contains(button)) return;
    const { discoverType, discoverCatalog, filter } = button.dataset;
    if (discoverType || discoverCatalog) {
      if (button.getAttribute('aria-pressed') === 'true') return;
      if (discoverType) DISCOVER.type = discoverType;
      else { DISCOVER.catalog = discoverCatalog; DISCOVER.filter = ''; }
      DISCOVER.instant = null; // each catalog starts with its own default
      refresh(discoverType ? `[data-discover-type="${discoverType}"]` : `[data-discover-catalog="${CSS.escape(discoverCatalog)}"]`);
    } else if (filter) {
      openFilter(filter);
    } else if ('instant' in button.dataset) {
      DISCOVER.instant = !instantOn();
      autoLoads = 0;
      refresh('[data-instant]', false);
      checkInstant(request);
    } else if ('more' in button.dataset) {
      DISCOVER.more = !DISCOVER.more;
      refresh('[data-more]', false);
    } else if ('watched' in button.dataset) {
      DISCOVER.hideWatched = !DISCOVER.hideWatched;
      autoLoads = 0;
      refresh('[data-watched]', false);
      checkInstant(request);
    } else if ('clear' in button.dataset) {
      const serverSide = DISCOVER.genre || DISCOVER.years || DISCOVER.minRating || (!['', 'match'].includes(DISCOVER.sort) && current().serverSort);
      Object.assign(DISCOVER, { genre: '', years: '', minRating: '', sort: 'match', mood: '', time: '', seasons: '', completion: '' });
      refresh('[data-filter]', Boolean(serverSide));
    }
  };

  function shownResults() {
    let list = results.slice();
    const catalog = current();
    if (DISCOVER.sort && !catalog.serverSort) {
      const year = (item) => parseInt(item.year, 10) || 0;
      const sorts = {
        newest: (a, b) => year(b) - year(a),
        oldest: (a, b) => (year(a) || 9999) - (year(b) || 9999),
        rating: (a, b) => (parseFloat(b.rating) || 0) - (parseFloat(a.rating) || 0),
      };
      if (sorts[DISCOVER.sort]) list.sort(sorts[DISCOVER.sort]);
    }
    if (DISCOVER.sort === 'match') list = bestMatch(list);
    if (DISCOVER.hideWatched) list = list.filter(item => !item.watched);
    list = list.filter(item => LOCAL_FILTERS.every(key => discoverPasses(item, key, DISCOVER[key]) === true));
    if (instantOn() && providers) list = list.filter(item => INSTANT.get(instantKey(item)) === true);
    return list;
  }

  function discoverTile(m) {
    const verdict = INSTANT.get(instantKey(m));
    const mark = verdict === true ? '<span class="instant-badge" aria-label="Instant link">⚡</span>'
      : verdict === false ? '<span class="instant-badge none">Not cached</span>' : '';
    const why = DISCOVER.sort === 'match' && m.similarTo
      ? `<div class="lc-s match-why" title="${esc(`Similar to ${m.similarTo} · ${m.sharedGenres.join(', ')}`)}">${esc(`Similar to ${m.similarTo} · ${m.sharedGenres.join(', ')}`)}</div>` : '';
    return tile(m).replace('</a>', `${mark}</a>`).replace(/<\/div><\/div>$/, () => `${why}</div></div>`);
  }

  function drawResults(focusFrom = null) {
    const restore = navigation.remember(box);
    const catalog = current();
    const shown = shownResults();
    const instant = instantOn() && providers;
    const pending = results.filter(item => !INSTANT.has(instantKey(item))).length;
    // Each piece is its own element so the interface language can translate it.
    const narrowed = activeFilters(catalog).map(def =>
      `<span>${esc(def.title)}</span>: <span>${esc(optionLabel(def.options, DISCOVER[def.key]))}</span>`);
    const fixed = catalog.options.length ? [`<span>${esc(DISCOVER.filter)}</span>`] : [];
    const line = [catalog.description && `<span>${esc(catalog.description)}</span>`, ...fixed, ...narrowed].filter(Boolean).join(' · ');
    let status = '';
    if (instant && results.length) {
      status = pending ? `Checking for instant links… ${results.length - pending} of ${results.length}`
        : `${results.filter(item => INSTANT.get(instantKey(item)) === true).length} of ${results.length} titles have an instant link`;
    } else if (!providers && DISCOVER.instant !== false && instantOn()) {
      status = 'Add a stream provider in Settings to check which titles have instant links.';
    }
    if (DISCOVER.sort === 'match' && history && history !== 'ok') {
      status = [status, history === 'signedOut' ? 'Sign in to get best matches. Showing catalog order.'
        : 'Finish a movie or episode to get best matches. Showing catalog order.'].filter(Boolean).join(' ');
    }
    const unknown = results.filter(item => LOCAL_FILTERS.some(key => discoverPasses(item, key, DISCOVER[key]) === null)).length;
    const missing = unknown ? `Titles left out for missing data: ${unknown}` : '';
    let grid;
    if (shown.length) grid = `<div class="lgrid discover-grid">${shown.map(discoverTile).join('')}</div>`;
    else if (instant && (pending || loading)) grid = '';
    else if (instant && results.length && !results.some(item => INSTANT.get(instantKey(item)) === true)) grid = `<div class="empty"><h2>No instant titles yet</h2><p class="muted">None of the titles checked so far is cached by your debrid service. ${offset !== null ? 'Load more to check further, or turn' : 'Turn'} off Instant only to see them all.</p></div>`;
    else if (loading) grid = '';
    else if (results.length) grid = `<div class="empty"><h2>No titles match</h2><p class="muted">Change the filters or turn off Hide watched.</p></div>`;
    else grid = '<div class="empty"><h2>No titles found</h2><p class="muted">Try a different catalog or clear the filters.</p></div>';
    box.innerHTML = `<div class="results-head"><h2 class="results-title">${esc(catalog.name)}</h2>
      ${line ? `<p class="catalog-description muted">${line}</p>` : ''}
      ${status ? `<p class="instant-status" role="status">${esc(status)}</p>` : ''}${missing ? `<p class="instant-status">${esc(missing)}</p>` : ''}</div>${grid}
      ${offset !== null ? `<button class="btn grey" id="more-discover"${loading ? ' aria-busy="true"' : ''}>${loading ? 'Loading…' : 'Load more'}</button>` : ''}`;
    $('#more-discover', box)?.addEventListener('click', () => loadPage(false));
    if (focusFrom !== null) box.querySelectorAll('.poster')[focusFrom]?.focus();
    else restore();
    // Endless results: the next page loads before you reach the end (scrolling, or the remote on the last rows),
    // and the focused title keeps its focus, so Down simply continues into the new rows.
    autoMore?.disconnect();
    const more = $('#more-discover', box);
    if (more && !loading && 'IntersectionObserver' in window) {
      autoMore = new IntersectionObserver((entries) => { if (entries.some((e) => e.isIntersecting)) loadPage(false, true); }, { rootMargin: '0px 0px 700px 0px' });
      autoMore.observe(more);
    }
  }
  box.addEventListener('focusin', (event) => {
    if (loading || offset === null || !event.target.matches?.('.poster')) return;
    const posters = [...box.querySelectorAll('.discover-grid .poster')];
    const at = posters.indexOf(event.target);
    if (at >= 0 && at >= posters.length - 12) loadPage(false, true);
  });

  async function loadPage(reset, automatic = false) {
    if (reset) { request++; results = []; offset = 0; autoLoads = 0; loading = false; }
    if (loading || offset === null) return;
    const token = request;
    const fromButton = document.activeElement?.id === 'more-discover';
    const shownBefore = shownResults().length;
    loading = true;
    if (reset) box.innerHTML = '<p class="muted" aria-busy="true">Loading titles…</p>';
    else if (!automatic) { autoLoads = 0; drawResults(); }
    const catalog = current();
    const params = new URLSearchParams({ type: DISCOVER.type, catalog: DISCOVER.catalog, filter: DISCOVER.filter,
      genre: DISCOVER.genre, years: DISCOVER.years, minRating: DISCOVER.minRating,
      sort: catalog.serverSort && DISCOVER.sort !== 'match' ? DISCOVER.sort : '', detail: DISCOVER.seasons ? '1' : '' });
    const ids = new Set(results.map((item) => item.id));
    const before = results.length;
    try {
      for (let fetched = 0; fetched < 2 && offset !== null; fetched++) {
        const previous = offset;
        params.set('skip', String(previous));
        const data = await api(`/api/discover/page?${params}`);
        if (token !== request || !box.isConnected) return;
        history = data.history || '';
        for (const item of data.items) {
          if (ids.has(item.id)) continue;
          ids.add(item.id);
          item.batch = previous;
          results.push(item);
        }
        offset = data.nextSkip > previous ? data.nextSkip : null;
        if (results.length > before) break;
      }
      loading = false;
      const grew = shownResults().length > shownBefore;
      drawResults(fromButton && grew && (['', 'match'].includes(DISCOVER.sort) || catalog.serverSort) ? shownBefore : null);
      checkInstant(token);
    } catch (error) {
      if (token !== request || !box.isConnected) return;
      loading = false;
      if (results.length) { drawResults(); toast(error.message); }
      else {
        box.innerHTML = `<p class="form-error">${esc(error.message)}</p><button class="btn grey" id="retry-discover">Try again</button>`;
        $('#retry-discover', box).onclick = () => loadPage(true);
      }
    }
  }

  // Ask the device which loaded titles have an instant link, 8 at a time, redrawing as answers arrive.
  async function checkInstant(token) {
    if (checking === token) return;
    checking = token;
    try {
      while (token === request && box.isConnected) {
        const batch = results.filter(item => !INSTANT.has(instantKey(item))).slice(0, 8);
        if (!batch.length) break;
        let data;
        try {
          data = await api(`/api/discover/availability?type=${encodeURIComponent(DISCOVER.type)}&ids=${batch.map(item => item.id).join(',')}`);
        } catch (_) { break; }
        if (token !== request || !box.isConnected) return;
        providers = data.providers !== false;
        if (!providers) { drawResults(); break; }
        for (const item of batch) {
          const verdict = data.items?.[item.id];
          INSTANT.set(instantKey(item), verdict === true ? true : verdict === false ? false : 'unknown');
        }
        drawResults();
      }
      // Narrowed grid: keep it useful by fetching a few more pages on its own.
      const narrowed = (instantOn() && providers) || DISCOVER.hideWatched || LOCAL_FILTERS.some(key => DISCOVER[key]);
      if (token === request && box.isConnected && narrowed && !loading && offset !== null &&
          shownResults().length < 12 && autoLoads < 4) {
        autoLoads++;
        if (checking === token) checking = 0;
        loadPage(false, true);
      }
    } finally {
      if (checking === token) checking = 0;
    }
  }

  function saveGrid(event) {
    const card = event.target.closest?.('.poster');
    if (!card) return;
    discoverSnapshot = { results: results.slice(), offset, providers, history, href: card.hash,
      y: scrollY, filters: JSON.stringify(DISCOVER) };
  }
  for (const event of ['focusin','click','keydown','contextmenu']) box.addEventListener(event, saveGrid, true);
  drawFilters();
  if (saved && saved.filters === JSON.stringify(DISCOVER)) {
    results = saved.results; offset = saved.offset; providers = saved.providers; history = saved.history;
    drawResults();
    const card = [...box.querySelectorAll('.poster')].find(a => a.hash === saved.href);
    card?.focus({preventScroll:true});
    window.scrollTo(0, saved.y);
    checkInstant(++request);
  } else await loadPage(true);
});

// ---------------------------------------------------------------- Title sheet (every poster, everywhere)
// One sheet for Home, Discover, Search and Library: play or resume, choose a stream, open the episode list,
// download, trailer and library actions. Continue watching items show Resume first, so OK twice resumes.
let sheetClosed = null; // run once when the title sheet closes, e.g. to refresh a changed page

function openTitlePage(m) {
  sheetClosed = null;
  closeSheet();
  if (!window.titleSource) window.titleSource = 'search';
  location.hash = `#/title/${m.type}/${m.id}`;
}

// Leaving the player lands on the movie's or series' details page, not on the page playback was
// started from (Home, Discover, Search, Library, Downloads). The page opens behind the player as it starts, so Back
// from the details page still returns to where you were. On TV boxes that close the app while the player runs,
// MainActivity reopens the same page.
function titleRoute(type, id) {
  const base = String(id || '').match(/^tt\d+/)?.[0];
  if (!base) return null;
  const kind = type === 'movie' || type === 'series' ? type : String(id).includes(':') ? 'series' : 'movie';
  return `#/title/${kind}/${base}`;
}
function showTitleBehindPlayer(type, id, replace = false) {
  const target = titleRoute(type, id);
  if (!target || location.hash === target) return false;
  sheetClosed = null;
  closeSheet();
  if (!replace) location.hash = target;
  // Started from this same title page: go back to it. A second copy in the history would make Back do nothing once.
  else if (cameFrom === target) history.back();
  else location.replace(target);
  return true;
}

function playLocal(id) {
  if (APP) { showTitleBehindPlayer(null, id); window.Android.play(id); }
  else location.hash = `#/play/${id}`;
}

function openTrailer(trailer) {
  if (APP && window.Android.openTrailer) window.Android.openTrailer(trailer);
  else window.open(`https://www.youtube.com/watch?v=${encodeURIComponent(trailer)}`, '_blank', 'noopener');
}

// The remote's Play button: play straight away without the sheet (series without a known episode open their list).
function quickPlay(m) {
  if (m.playId) return playDirect(m.type, m.playId, m.local);
  if (m.type === 'movie' && APP) return playDirect('movie', m.id, m.download?.state === 'downloaded');
  openTitlePage(m);
}

async function titleSheet(m) {
  const { id, type } = m;
  const page = location.hash;
  const metadata = (x) => [x.year, x.runtime, x.rating && `★ ${x.rating}`, ...(x.genres || []).slice(0, 3)].filter(Boolean).join(' · ') || typeName(type);
  const progress = [m.label, m.epTitle].filter(Boolean).join(' · ');
  sheet(`<div class="title-sheet discover-preview">
    <div class="preview-summary">${m.poster ? `<img class="preview-poster" src="${esc(m.poster)}" alt="" onerror="this.remove()">` : ''}
      <div><h3>${esc(m.name)}</h3><p class="preview-meta muted small">${esc(metadata(m))}</p>${progress ? `<p class="preview-progress small">${esc(progress)}</p>` : ''}</div></div>
    <p class="preview-description muted" aria-live="polite">${t('PREVIEW_LOADING')}</p>
    </div><div class="title-actions" role="group" aria-label="${esc(m.name)}"></div>`);
  const panel = $('.title-sheet', actionSheet);
  const box = $('.title-actions', actionSheet);
  const current = () => !actionSheet.hidden && panel.isConnected && location.hash === page;
  let actions = [];
  const go = (run) => () => { closeSheet(); run(); };

  function draw(focusFirst) {
    const focused = document.activeElement?.closest?.('[data-act]')?.dataset.act;
    box.innerHTML = actions.map((a) => `<button class="opt" data-act="${a.key}"${a.disabled ? ' disabled' : ''}>${a.icon}<span>${esc(a.label)}${a.sub ? `<span class="sub">${esc(a.sub)}</span>` : ''}</span></button>`).join('');
    box.querySelectorAll('[data-act]').forEach((button) => {
      const action = actions.find((a) => a.key === button.dataset.act);
      button.onclick = () => action.run(button);
    });
    const again = focused && box.querySelector(`[data-act="${focused}"]`);
    if (again) again.focus({ preventScroll: true });
    else if (focusFirst && (document.activeElement === $('.sheet-close', actionSheet) || !actionSheet.contains(document.activeElement))) {
      box.querySelector('[data-act]:not(:disabled)')?.focus();
    }
  }

  // Continue watching knows what to resume before the details arrive.
  if (m.playId && APP) {
    actions = [{ key: 'play', icon: ICON.play, label: m.type === 'series' ? `${t('RESUME')} ${progress.replace(/^Next: /, '')}` : t('RESUME'),
      run: go(() => playDirect(type, m.playId, m.local)) }];
    draw(true);
  }

  let T;
  try {
    [T] = await Promise.all([api(`/api/title/${encodeURIComponent(type)}/${encodeURIComponent(id)}`), LIB ? null : loadLibrary().catch(() => {})]);
  } catch {
    if (!current()) return;
    $('.preview-description', panel).textContent = t('PREVIEW_UNAVAILABLE');
    actions.push({ key: 'details', icon: ICON.info, label: t('PREVIEW_SHOW'), run: () => openTitlePage(m) });
    draw(true);
    return;
  }
  if (!current()) return;
  $('h3', panel).textContent = T.name || m.name;
  actionSheet.setAttribute('aria-label', T.name || m.name);
  $('.preview-meta', panel).textContent = metadata({ ...m, ...T });
  const progressLine = () => {
    const w = watchOf(id);
    if (type === 'movie') return T.watch?.status === 'watched' ? `✓ ${t('WATCHED')}` : T.watch?.status === 'progress' ? t('PCT_WATCHED', { n: T.watch.pct }) : '';
    const aired = (T.seasons || []).filter((s) => s.season > 0).flatMap((s) => s.episodes).filter((e) => !e.upcoming);
    if (aired.length && T.watchedCount >= aired.length) return `✓ ${t('WATCHED')}`;
    return T.watchedCount ? `${t('N_WATCHED', { n: T.watchedCount })}${aired.length ? ` / ${aired.length}` : ''}` : w?.status === 'progress' ? t('IN_PROGRESS') : '';
  };
  const showProgress = () => {
    if (!current() || progress) return;
    let line = $('.preview-progress', panel);
    const text = progressLine();
    if (!line) { if (!text) return; $('.preview-meta', panel).insertAdjacentHTML('afterend', '<p class="preview-progress small"></p>'); line = $('.preview-progress', panel); }
    line.textContent = text; line.hidden = !text;
  };
  showProgress();
  const description = $('.preview-description', panel);
  description.hidden = !T.description;
  description.textContent = T.description || '';
  const lead = (T.cast || []).slice(0, 4).map((p) => p.name);
  const heads = (T.director || []).slice(0, 2).map((p) => p.name);
  if (lead.length || heads.length) description.insertAdjacentHTML('afterend', `<p class="preview-credits small">${
    [lead.length && `<b>${esc(t('STARRING'))}</b> ${esc(lead.join(', '))}`, heads.length && `<b>${esc(T.creators ? t('CREATORS') : t('DIRECTOR'))}</b> ${esc(heads.join(', '))}`].filter(Boolean).join(' · ')}</p>`);
  if (T.background) {
    const art = new Image();
    art.className = 'preview-background';
    art.alt = '';
    art.onload = () => { if (!current()) return; panel.prepend(art); if (box.contains(document.activeElement)) document.activeElement.scrollIntoView({ block: 'nearest' }); };
    art.src = T.background;
  }
  if (APP && T.online) prefetchStreams(type, type === 'movie' ? id : (T.upNext || m.playId));

  const signedIn = !!LIB?.settings?.signedIn;
  const resumable = (eid, pct) => { const p = progressOf(eid); return !!pct || !!(p && p.dur && !p.finished && p.pos > 30); };
  const changed = () => {
    SLIB = null;
    forceLibraryRefresh = true;
    loadWatchMarks(true);
    const tab = window.titleSource;
    if (tab === 'library' || tab === 'home') sheetClosed = render;
  };
  const toggle = (action, done, message) => async (button) => {
    if (button.hasAttribute('aria-busy')) return;
    button.setAttribute('aria-busy', 'true');
    try {
      await api('/api/library/item', { id, type, action: action() });
      done();
      changed();
      showProgress();
      toast(message());
      build();
    } catch (error) {
      if (current()) toast(error.message);
    } finally { button.removeAttribute('aria-busy'); }
  };

  function build() {
    const list = [];
    const add = (key, icon, label, run, sub = '', disabled = false) => list.push({ key, icon, label, run, sub, disabled });
    if (type === 'movie') {
      const d = T.download || { state: 'none' };
      const resume = resumable(id, T.watch?.status === 'progress' && T.watch.pct);
      if (d.state === 'downloaded') add('play', ICON.play, resume ? t('RESUME') : t('PLAY'), go(() => playLocal(id)), t('SHEET_FROM_DEVICE'));
      else if (APP && T.online) {
        add('play', ICON.play, resume ? t('RESUME') : t('PLAY_NOW'), go(() => playOnline('movie', id)), t('SHEET_BEST_STREAM'));
        add('stream', ICON.hd, t('CHOOSE_STREAM'), go(() => playOnline('movie', id, true)), t('SHEET_CHOOSE_STREAM_DESC'));
      }
      if (d.state === 'downloaded') add('file', ICON.check, `${t('DOWNLOADED')} · ${fmt(d.size)}`, () => localMenu(id), t('SHEET_FILE_DESC'));
      else if (['downloading', 'queued', 'paused'].includes(d.state)) {
        add('job', ICON.down, d.state === 'queued' ? t('WAITING_DOWNLOAD') : d.state === 'paused' ? `${t('PAUSED')} · ${d.pct}%` : `${t('DOWNLOADING')} ${d.pct}%`,
          () => jobMenu(d.jobId, d.state, T.name));
      } else if (T.online) {
        add('download', ICON.down, t('DOWNLOAD'), go(() => startDownload('movie', id, T)), d.state === 'error' ? d.error : t('SHEET_DOWNLOAD_DESC'));
        add('quality', ICON.hd, t('CHOOSE_QUALITY'), go(() => pickStream('movie', id, T)), t('SHEET_QUALITY_DESC'));
      }
    } else {
      const seasons = (T.seasons || []).filter((s) => s.season > 0);
      const episodes = seasons.flatMap((s) => s.episodes).filter((e) => !e.upcoming);
      const nextId = T.upNext || m.playId || episodes[0]?.id;
      const next = episodes.find((e) => e.id === nextId);
      if (next) {
        const [, s, e] = next.id.split(':');
        const label = `${resumable(next.id, next.pct) ? t('RESUME') : t('PLAY')} ${code(s, e)}`;
        if (next.download.state === 'downloaded') add('play', ICON.play, label, go(() => playLocal(next.id)), next.title);
        else if (APP && T.online) {
          add('play', ICON.play, label, go(() => playOnline('series', next.id)), next.title);
          add('stream', ICON.hd, `${t('CHOOSE_STREAM')} · ${code(s, e)}`, go(() => playOnline('series', next.id, true)), t('SHEET_CHOOSE_STREAM_DESC'));
        }
      }
      add('episodes', ICON.film, t('CHOOSE_EPISODE'), () => openTitlePage(m),
        seasons.length ? t('SHEET_SEASONS', { s: seasons.length, e: episodes.length }) : '');
      if (T.online) {
        const start = Math.max(0, episodes.findIndex((e) => e.id === nextId));
        const todo = episodes.slice(start).filter((e) => !e.watched && e.download.state === 'none');
        const getNext = (count) => go(async () => {
          try {
            const r = await api('/api/get-next', { imdbId: id, count });
            toast(r.queued ? `Downloading ${r.queued} episode${r.queued === 1 ? '' : 's'}` : 'Nothing new to download');
            if (window.titleSource === 'library') setTimeout(() => loadAccountLib(true), 2500);
          } catch (error) { toast(error.message); }
        });
        if (todo.length) {
          const [, s, e] = todo[0].id.split(':');
          add('download', ICON.down, `${t('DOWNLOAD')} ${code(s, e)}`, getNext(1), todo[0].title);
        }
        if (todo.length > 1) add('download5', ICON.down, t('SHEET_DOWNLOAD_NEXT', { n: Math.min(5, todo.length) }), getNext(5));
        if (todo.length > 5) add('downloadall', ICON.down, t('SHEET_DOWNLOAD_ALL', { n: todo.length }), getNext(50), t('SHEET_ONE_BY_ONE'));
      }
    }
    if (T.trailer && /^[A-Za-z0-9_-]{6,20}$/.test(T.trailer)) add('trailer', ICON.film, t('TRAILER'), () => openTrailer(T.trailer));
    if (signedIn) {
      add('library', T.saved ? ICON.ok : ICON.plus, T.saved ? t('PREVIEW_REMOVE') : t('PREVIEW_SAVE'),
        toggle(() => (T.saved ? 'remove' : 'add'), () => { T.saved = !T.saved; }, () => (T.saved ? 'Added to My Library' : 'Removed from My Library')));
      if (type === 'movie') {
        const watched = () => T.watch?.status === 'watched';
        add('watched', ICON.eye, watched() ? t('MARK_UNWATCHED') : t('MARK_WATCHED'),
          toggle(() => (watched() ? 'unwatched' : 'watched'), () => { T.watch = { ...(T.watch || {}), status: watched() ? 'new' : 'watched' }; }, () => (watched() ? 'Marked watched' : 'Marked unwatched')));
      }
      if (T.canDismiss) {
        add('dismiss', ICON.x, t('SHEET_DISMISS'), async () => {
          try {
            await api('/api/library/item', { id, type, action: 'dismiss' });
            changed();
            document.querySelectorAll(`[data-card="cw:${CSS.escape(`${type}/${id}`)}"]`).forEach((card) => card.remove());
            closeSheet();
            toast('Removed from Continue Watching');
          } catch (error) { toast(error.message); }
        });
      }
    }
    if (type === 'movie') add('details', ICON.info, t('MOVIE_DETAILS'), () => openTitlePage(m), t('SHEET_DETAILS_DESC'));
    actions = list;
    draw(true);
  }
  build();
}

function filterSelect(id, label, options, value) {
  return `<label for="${id}">${label}<select id="${id}" aria-label="${esc(label)}">${options.map(([key, name]) =>
    `<option value="${esc(key)}"${key === value ? ' selected' : ''}>${esc(name)}</option>`).join('')}</select></label>`;
}

// ---------------------------------------------------------------- Search tab
let lastQuery = '';
// Voice search and "Search for … on AtlasMedia Player" from Google Assistant.
route(/^\/search\/(.+)$/, async (q) => { lastQuery = q.slice(0, 100); location.replace('#/search'); });
route(/^\/explore$/, () => explore.page()); // explore.js
window.voiceSearchResult = (q) => {
  if (location.hash === '#/explore') { explore.voice(q); return; }
  lastQuery = String(q).slice(0, 100);
  if (location.hash === '#/search' && $('#q')) { $('#q').value = lastQuery; runSearch(lastQuery); } else location.hash = '#/search';
};
route(/^\/search$/, async () => {
  window.titleSource = 'search';
  const mic = APP && window.Android.voiceSearch ? `<button class="mic" id="mic" aria-label="Voice search" title="Voice search">${ICON.mic}</button>` : '';
  $('#app').innerHTML = `${pageHeader('Search', { brand: true })}<div class="page">
    <div class="searchrow"><label class="searchbox">${ICON.search}<input id="q" type="search" placeholder="Search movies and series" autocomplete="off" value="${esc(lastQuery)}"></label>${mic}</div>
    <div id="results"></div></div>`;
  const input = $('#q');
  if ($('#mic')) $('#mic').onclick = () => window.Android.voiceSearch();
  let t;
  input.oninput = () => { clearTimeout(t); t = setTimeout(() => runSearch(input.value), 350); };
  if (!lastQuery && !$('#app').inert) input.focus();
  await loadLibrary().catch(() => {});
  await runSearch(lastQuery);
});

// Every title card (catalog poster, Continue watching, Library) registers its data here, so one handler can
// open the same title sheet everywhere: choose to play, pick a stream, open the episode list or download.
const CARD = new Map();
function registerCard(key, m) { CARD.set(key, m); return esc(key); }
const typeName = (type) => (type === 'series' ? t('TYPE_SERIES') : t('TYPE_MOVIE'));

// Watch status for catalog posters (Discover, Home, Search): from the account library, the quick preview first
// (movies watched / in progress, series started), then the full library (series watched or episodes left).
let WATCH = null; let watchLoading = null;
let watchRevision = 0;
function resetAccountCache() {
  ++libraryRevision; ++watchRevision;
  SLIB = WATCH = watchLoading = null;
  libraryLoadedAt = 0; librarySig = '';
}
function indexWatch(items) {
  WATCH = new Map(items.map(item => [item.id, item]));
  markPosters();
}
function watchOf(id) { return WATCH?.get(id) || null; }
function watchMark(m) {
  const w = watchOf(m.id);
  if (!w) return '';
  const pct = w.type === 'series' ? (w.total ? Math.round((w.watched / w.total) * 100) : 0) : (w.status === 'progress' ? w.pct : 0);
  if (w.status === 'watched') return `<span class="seen-mark" title="${esc(t('WATCHED'))}">${ICON.ok}</span>`;
  if (w.status !== 'progress') return '';
  const label = w.type === 'series' && w.total ? `${w.watched}/${w.total}` : pct ? t('PCT_WATCHED', { n: pct }) : '';
  return `<span class="seen-mark part" title="${esc(label)}">${ICON.eye}</span>${pct ? `<div class="prog"><i style="width:${pct}%"></i></div>` : ''}`;
}
function markPosters(root = document) {
  root.querySelectorAll('a.poster[data-card]:not(.cont)').forEach((el) => {
    const m = CARD.get(el.dataset.card);
    const slot = el.querySelector('.wmark');
    if (m && slot) slot.innerHTML = watchMark(m);
  });
}
async function loadWatchMarks(force = false) {
  if (!force && (WATCH || watchLoading)) return watchLoading;
  const revision = ++watchRevision;
  watchLoading = api('/api/account-library?preview=1').then(preview => {
    if (revision === watchRevision) indexWatch(preview.signedIn ? preview.items : []);
  }).catch(() => {}).finally(() => {
    if (revision === watchRevision) watchLoading = null;
  });
  return watchLoading;
}

function posterCard(m) {
  const local = LIB && LIB.library.some((x) => x.id === m.id);
  const key = registerCard(`${m.type}/${m.id}`, m);
  if (!WATCH && !watchLoading) loadWatchMarks();
  return `<a class="poster" href="#/title/${m.type}/${m.id}" data-card="${key}" aria-label="${esc(m.name)}">${m.poster ? `<img src="${esc(m.poster)}" alt="" loading="lazy" onerror="this.remove()">` : ''}<div class="ph">${esc(m.name)}</div>${m.rating || m.episodes ? `<span class="rate">${[m.rating && `★ ${esc(m.rating)}`, m.episodes && `${esc(m.episodes)} ${t('EPISODES_SHORT')}`].filter(Boolean).join(' · ')}</span>` : ''}${local ? `<span class="badge">${ICON.ok}</span>` : ''}<span class="wmark">${watchMark(m)}</span></a>`;
}

// A poster with its title and year underneath. Shelves show the caption when "Show title under catalog items"
// is on; grids always show it so a long list stays readable.
function tile(m) {
  return `<div class="tile">${posterCard(m)}<div class="tile-cap"><div class="lc-t">${esc(m.name)}</div><div class="lc-s">${esc([m.year, typeName(m.type)].filter(Boolean).join(' · '))}</div></div></div>`;
}
const shelf = (title, items, heading = 'h3') => `<section class="rowline"><${heading}>${esc(title)}</${heading}><div class="scroller">${items}</div></section>`;

function contCard(m) {
  const d = m.download || {};
  const mark = d.state === 'downloaded' ? `<span class="badge">${ICON.ok}</span>` : ['downloading', 'queued'].includes(d.state) ? `<span class="badge dl">${ICON.down}</span>` : '';
  // Choosing a Continue watching item opens its title sheet with Resume first, so OK twice resumes.
  const playId = m.type === 'series' ? (m.next || '') : m.id;
  const key = registerCard(`cw:${m.type}/${m.id}`, { ...m, playId, local: d.state === 'downloaded' });
  return `<a class="poster cont" href="#/title/${m.type}/${m.id}" data-card="${key}" aria-label="${esc([m.name, m.label].filter(Boolean).join(', '))}">${m.poster ? `<img src="${esc(m.poster)}" alt="" loading="lazy" onerror="this.remove()">` : `<div class="ph">${esc(m.name)}</div>`}<div class="cap"><b>${esc(m.name)}</b><span>${esc([m.label, m.epTitle].filter(Boolean).join(' · '))}</span></div>${mark}${m.pct ? `<div class="prog"><i style="width:${m.pct}%"></i></div>` : ''}</a>`;
}

async function runSearch(q) {
  lastQuery = q.trim();
  const box = $('#results');
  if (!box) return;
  try {
    if (!lastQuery) {
      const [{ rows }, cont] = await Promise.all([api('/api/discover'), api('/api/continue').catch(() => ({ items: [] }))]);
      if (!rows.length) throw new Error('offline');
      const contRow = cont.items.length ? shelf(t('CONTINUE_WATCHING'), cont.items.map(contCard).join(''), 'h2') : '';
      box.innerHTML = contRow + rows.map((r) => shelf(r.title, r.items.map(tile).join(''))).join('');
    } else {
      const { results } = await api(`/api/search?q=${encodeURIComponent(lastQuery)}`);
      box.innerHTML = results.length ? `<h2 class="results-title">${esc(t('SEARCH_RESULTS', { n: results.length }))}</h2><div class="lgrid">${results.map(tile).join('')}</div>` : `<div class="empty"><h2>No results for “${esc(lastQuery)}”</h2></div>`;
    }
  } catch {
    box.innerHTML = `<div class="empty"><div class="big">${ICON.err}</div><h2>You're offline</h2><p class="muted">Search needs internet. Your downloads are ready to watch.</p><a class="btn white" style="margin:20px auto 0;max-width:260px" href="#/downloads">Go to Downloads</a></div>`;
  }
}


// ---------------------------------------------------------------- Categories
let CATS = [];
function categoryRow(category) {
  const n = category.titles?.length || 0;
  return `<div class="r cat-row"><span class="grow"><b>${esc(category.name)}</b><small>${esc(category.description || '')}</small>
    <small>${n} title${n === 1 ? '' : 's'}</small></span>
    <div class="cat-actions"><a class="btn grey" href="#/categories/${esc(category.id)}">Titles</a><button class="btn grey" data-cat-edit="${esc(category.id)}">Edit</button><button class="btn grey" data-cat-delete="${esc(category.id)}" aria-label="Delete ${esc(category.name)}">Delete</button></div></div>`;
}
function categoryEditor(category) {
  const editing = Boolean(category);
  sheet(`<h3>${editing ? 'Edit category' : 'New category'}</h3>
    <p class="muted small">Add titles with “Titles” on the Categories page, or with “Add to category” on any movie or series page.</p>
    <label class="r"><span class="grow"><b>Name</b><small>A short name, for example Speed.</small></span><input id="cat-name" class="ta" maxlength="40" value="${esc(category?.name || '')}"></label>
    <label class="r"><span class="grow"><b>Keywords</b><small>Optional. Comma-separated words that help fill the category automatically, for example car, racing, restoration.</small></span><input id="cat-keywords" class="ta" value="${esc((category?.keywords || []).join(', '))}"></label>
    <label class="r"><span class="grow"><b>Description</b><small>Optional.</small></span><input id="cat-description" class="ta" maxlength="200" value="${esc(category?.description || '')}"></label>
    <div class="row-actions"><button class="btn blue" id="cat-save">${editing ? 'Save' : 'Create'}</button></div>`);
  $('#cat-save').onclick = async () => {
    const name = $('#cat-name').value.trim();
    if (!name) { toast('Give the category a name.'); return; }
    const keywords = $('#cat-keywords').value.split(',').map(k => k.trim()).filter(Boolean);
    try {
      await api('/api/categories/save', { id: category?.id || null, name, description: $('#cat-description').value, keywords });
      closeSheet(); await drawCategories();
      toast(editing ? 'Category saved' : 'Category created');
    } catch (e) { toast(e.message); }
  };
}
async function drawCategories() {
  const root = $('#category-body');
  if (!root) return;
  let categories;
  try { ({ categories } = await api('/api/categories')); } catch (e) {
    root.innerHTML = `<p class="form-error">${esc(e.message)}</p>`; return;
  }
  CATS = categories;
  const custom = categories;
  root.innerHTML = `<p class="muted">Categories appear in Discover and in the Library filter. A title can be in several categories.</p>
    <section><h2 class="section-title">My categories</h2><div class="set">${custom.length ? custom.map(categoryRow).join('') : '<div class="r"><span class="grow muted">No categories yet. Choose “New category” to create one.</span></div>'}</div></section>`;
  root.querySelectorAll('[data-cat-edit]').forEach(button => {
    button.onclick = () => categoryEditor(custom.find(c => c.id === button.dataset.catEdit));
  });
  root.querySelectorAll('[data-cat-delete]').forEach(button => {
    button.onclick = async () => {
      if (!confirm('Delete this category?')) return;
      try { await api('/api/categories/delete', { id: button.dataset.catDelete }); await drawCategories(); toast('Category deleted'); }
      catch (e) { toast(e.message); }
    };
  });
}
/** One category's titles: remove any, and add more by searching. */
route(/^\/categories\/(c_[A-Za-z0-9_]+)$/, async (id) => {
  const screen = location.hash;
  $('#app').innerHTML = `${pageHeader('Category', { back: '#/categories' })}<div class="page" id="cat-titles"><p class="muted">Loading titles…</p></div>`;
  const draw = async (focus) => {
    let category; let items;
    try {
      ({ categories: CATS } = await api('/api/categories'));
      category = CATS.find((c) => c.id === id);
      if (!category) { $('#cat-titles').innerHTML = '<p class="form-error">This category no longer exists.</p>'; return; }
      ({ items } = await api('/api/categories/titles', { id }));
    } catch (e) { $('#cat-titles').innerHTML = `<p class="form-error">${esc(e.message)}</p>`; return; }
    if (location.hash !== screen) return;
    $('.page-heading h1')?.replaceChildren(document.createTextNode(category.name));
    $('#cat-titles').innerHTML = `<p class="muted">${esc(category.description || '')}</p>
      <div class="section-title">Add titles</div>
      <form id="cat-search" class="connect-form"><label for="cat-q">Search for a movie or series</label>
        <input id="cat-q" class="ta" type="search" autocapitalize="none" spellcheck="false" placeholder="Title">
        <button class="btn grey" type="submit">Search</button></form>
      <div class="set" id="cat-found"></div>
      <div class="section-title">${items.length} title${items.length === 1 ? '' : 's'} in ${esc(category.name)}</div>
      <div class="set">${items.length ? items.map((m) => `<div class="r"><span class="grow"><b>${esc(m.name)}</b><small>${esc([m.type === 'series' ? 'Series' : m.type === 'movie' ? 'Movie' : '', m.year].filter(Boolean).join(' · '))}</small></span>
        ${m.type ? `<a class="btn grey" href="#/title/${esc(m.type)}/${esc(m.id)}">Open</a>` : ''}<button class="btn grey" data-cat-remove="${esc(m.id)}" aria-label="Remove ${esc(m.name)}">Remove</button></div>`).join('') : '<div class="r"><span class="grow muted">No titles yet. Search above to add some.</span></div>'}</div>`;
    const change = async (imdbId, add) => {
      try { await api('/api/categories/title', { id, imdbId, add }); toast(add ? 'Added to category' : 'Removed from category'); await draw(add ? '#cat-q' : null); }
      catch (e) { toast(e.message); }
    };
    document.querySelectorAll('[data-cat-remove]').forEach((b) => { b.onclick = () => change(b.dataset.catRemove, false); });
    $('#cat-search').onsubmit = async (event) => {
      event.preventDefault();
      const q = $('#cat-q').value.trim();
      if (!q) return;
      const found = $('#cat-found');
      found.innerHTML = '<div class="r"><span class="grow muted">Searching…</span></div>';
      try {
        const { results } = await api(`/api/search?q=${encodeURIComponent(q)}`);
        const have = new Set(category.titles || []);
        const usable = results.filter((m) => /^tt\d+$/.test(m.id));
        found.innerHTML = usable.length ? usable.slice(0, 12).map((m) => `<div class="r"><span class="grow"><b>${esc(m.name)}</b><small>${esc([m.type === 'series' ? 'Series' : 'Movie', m.year || m.releaseInfo].filter(Boolean).join(' · '))}</small></span>
          ${have.has(m.id) ? '<span class="muted small">Already added</span>' : `<button class="btn blue" data-cat-add="${esc(m.id)}">Add</button>`}</div>`).join('') : `<div class="r"><span class="grow muted">No results for “${esc(q)}”.</span></div>`;
        found.querySelectorAll('[data-cat-add]').forEach((b) => { b.onclick = () => change(b.dataset.catAdd, true); });
        navigation.focus(found.querySelector('[data-cat-add]') || $('#cat-q'));
      } catch (e) { found.innerHTML = `<div class="r"><span class="grow form-error">${esc(e.message)}</span></div>`; }
    };
    if (focus) navigation.focus($(focus));
  };
  await draw();
});
route(/^\/categories$/, async () => {
  $('#app').innerHTML = `${pageHeader('Categories', { back: '#/discover', action: `<button class="header-action" id="cat-new">New category</button>` })}<div class="page" id="category-body"><p class="muted">Loading categories…</p></div>`;
  $('#cat-new').onclick = () => categoryEditor(null);
  await drawCategories();
});

// ---------------------------------------------------------------- Library tab (account library, poster grid)
let forceLibraryRefresh = false;
let LIBF = { type: 'all', category: 'all', filter: 'all', sort: 'recent' }; let SLIB = null;
// How many posters the grid currently renders. Growing as the user scrolls is fine; what must not happen is that the
// next redraw inherits that number and rebuilds the whole library every time the filters change.
let libWindow = 42;
let LIB_CATS = [];
const LIB_FILTERS = [['all', 'Remaining'], ['watched', 'Watched'], ['unwatched', 'Unwatched'], ['progress', 'In progress'], ['downloaded', 'Downloaded']];
const LIB_TYPES = [['all', 'All'], ['movie', 'Movies'], ['series', 'Series']];
function libMatch(m, filter = LIBF.filter) {
  if (LIBF.type !== 'all' && m.type !== LIBF.type) return false;
  if (LIBF.category !== 'all' && !(m.categories || []).includes(LIBF.category)) return false;
  if (filter === 'watched') return m.status === 'watched';
  if (m.status === 'watched') return false;
  switch (filter) {
    case 'unwatched': return m.status === 'new';
    case 'progress': return m.status === 'progress' || (m.type === 'series' && m.watched > 0 && m.unwatched > 0);
    case 'downloaded': return m.type === 'series' ? m.downloaded > 0 : m.download && m.download.state === 'downloaded';
    default: return true;
  }
}
function libCard(m) {
  const dl = m.type === 'movie' ? m.download && m.download.state === 'downloaded' : m.downloaded > 0;
  const pct = m.type === 'movie' ? (m.status === 'progress' ? m.pct : 0) : (m.total ? Math.round((m.watched / m.total) * 100) : 0);
  const corner = m.status === 'watched' ? `<span class="lc-seen">${ICON.ok}</span>` : m.type === 'series' && m.unwatched > 0 && m.watched > 0 ? `<span class="lc-new">${m.unwatched}</span>` : '';
  const sub = m.type === 'series' ? (m.next ? `${m.next.code} · ${esc(m.next.title)}` : m.status === 'watched' ? 'All caught up' : m.total == null ? typeName(m.type) : `${m.total} episodes`) : m.status === 'watched' ? 'Watched' : m.status === 'progress' ? `${m.pct}% watched` : 'Not watched';
  return `<button class="lcard" data-lib="${m.id}" data-card="${registerCard(`lib:${m.id}`, m)}"><div class="lc-img">${m.poster ? `<img src="${esc(m.poster)}" alt="" loading="lazy" onerror="this.remove()">` : `<div class="ph">${esc(m.name)}</div>`}${corner}${dl ? `<span class="lc-dl">${ICON.down}</span>` : ''}${pct ? `<div class="prog"><i style="width:${pct}%"></i></div>` : ''}</div><div class="lc-t">${esc(m.name)}</div><div class="lc-s">${sub}</div></button>`;
}
function libSorted(list) {
  const a = list.filter(item => libMatch(item));
  if (LIBF.sort === 'az' || LIBF.sort === 'za') a.sort((x, y) => (LIBF.sort === 'az' ? 1 : -1) * x.name.localeCompare(y.name));
  else if (LIBF.sort === 'most-watched') a.sort((x, y) => (y.timesWatched || y.watched || 0) - (x.timesWatched || x.watched || 0));
  else if (LIBF.sort === 'watched' || LIBF.sort === 'not-watched') a.sort((x, y) => (LIBF.sort === 'watched' ? 1 : -1) * (Number(y.status === 'watched') - Number(x.status === 'watched')));
  else if (LIBF.sort === 'recent') a.sort((x, y) => (y.added || '').localeCompare(x.added || ''));
  else a.sort((x, y) => (y.lastWatched || 0) - (x.lastWatched || 0));
  return a;
}
function drawLibrary(mode) {
  const box = $('#libbody'); if (!box || !SLIB) return;
  // 'filter': a filter changed, so focus goes back to the controls and the grid starts from the first screen.
  // 'enter': the tab was just opened, so restore the poster the user left on and render up to it.
  // Otherwise (refresh, change feed) keep the place: the user is looking at the middle of the grid.
  if (mode === 'filter' || mode === 'enter') libWindow = 42;
  const focusIndex = mode === 'filter' ? 0 : (history.state?.focus?.index || 0) + 10;
  const items = SLIB.items;
  const cont = items.filter((m) => !m.dismissed && libMatch(m, 'all')).filter((m) => (m.type === 'movie' && m.status === 'progress') || (m.type === 'series' && m.next && m.watched > 0)).slice(0, 15);
  const saved = items.filter((item) => item.inLibrary !== false || item.status === 'watched');
  const list = libSorted(saved);
  const limit = Math.max(42, libWindow, focusIndex);
  const counts = Object.fromEntries(LIB_FILTERS.map(([k]) => [k, saved.filter((m) => libMatch(m, k)).length]));
  const parts = [`<div class="filter-bar">
    ${filterSelect('libtype', 'Type', LIB_TYPES, LIBF.type)}
    ${filterSelect('libcat', 'Category', [['all', 'All'], ...LIB_CATS.map(c => [c.id, c.name])], LIBF.category)}
    ${filterSelect('libsort', 'Sort by', [['recent', 'Recent'], ['last-watched', 'Last watched'], ['az', 'A-Z'], ['za', 'Z-A'],
      ['most-watched', 'Most watched'], ['watched', 'Watched first'], ['not-watched', 'Unwatched first']], LIBF.sort)}
    </div>`, `${cont.length && LIBF.filter === 'all' ? shelf(t('CONTINUE_WATCHING'), cont.map((m) => contCard({ ...m, next: m.next?.id, label: m.type === 'series' ? `Next: ${m.next.code}` : `${m.pct}% watched`, epTitle: m.next && m.next.title, pct: m.next ? m.next.pct : m.pct, download: m.next ? m.next.download : m.download })).join(''), 'h2') : ''}`,
    `<div class="lib-heading"><h2>${LIBF.filter === 'watched' ? 'Watched' : 'Remaining titles'}</h2><span>${list.length} ${list.length === 1 ? "title" : "titles"}</span></div>`,
    `<div class="chips" aria-label="Library filters">${LIB_FILTERS.map(([k, l]) => `<button class="chip${LIBF.filter === k ? ' on' : ''}" data-f="${k}" aria-pressed="${LIBF.filter === k}">${l}<span>${counts[k]}</span></button>`).join('')}
    </div>`];
  const ids = list.map((m) => m.id).join();
  const old = box.drawn;
  if (!mode && old && list.length && old.ids === ids) { updateLibrary(box, parts, list); return; }
  const restore = navigation.remember(box);
  const drawn = box.drawn = { ids, parts, list, cards: list.slice(0, limit).map(libCard) };
  box.innerHTML = `${parts.join('')}
    ${list.length ? `<div class="lgrid">${drawn.cards.join('')}</div>` : `<div class="empty"><h2>${items.length ? 'No matching titles' : 'Your library is empty'}</h2><p class="muted">${items.length ? 'Choose a different filter to see more titles.' : 'Add titles to your library, then refresh here.'}</p></div>`}`;
  const grid = box.querySelector('.lgrid');
  if (grid && list.length > limit) {
    const append = () => {
      if (!grid.isConnected || grid.children.length >= list.length) return;
      const start = grid.children.length;
      const more = drawn.list.slice(start, start + 42).map(libCard);
      drawn.cards.push(...more);
      grid.insertAdjacentHTML('beforeend', more.join(''));
      libWindow = Math.max(libWindow, grid.children.length);
      if (grid.children.length < list.length) observe();
    };
    const observer = new IntersectionObserver(entries => {
      if (entries.some(e => e.isIntersecting)) { observer.disconnect(); append(); }
    }, {rootMargin:'500px'});
    const observe = () => observer.observe(grid.children[grid.children.length - 14] || grid.lastElementChild);
    grid.addEventListener('focusin', event => {
      if (Array.prototype.indexOf.call(grid.children, event.target) >= grid.children.length - 14) {
        observer.disconnect(); append();
      }
    });
    observe();
  }
  restore();
  wireLibrary(box);
}
// The same titles in the same order: replace only the posters and the parts above them that look different. After
// playback that is usually one card and Continue watching, so the grid doesn't blink or lose its place.
function updateLibrary(box, parts, list) {
  const drawn = box.drawn;
  const cards = list.slice(0, drawn.cards.length).map(libCard);
  drawn.list = list;
  const restore = navigation.remember(box);
  let changed = false;
  const grid = box.querySelector('.lgrid');
  cards.forEach((html, i) => { if (html !== drawn.cards[i]) { grid.children[i].outerHTML = html; changed = true; } });
  const nodes = [box.querySelector('.filter-bar'), box.querySelector('.rowline'), box.querySelector('.lib-heading'), box.querySelector('.chips')];
  parts.forEach((html, i) => {
    if (html === drawn.parts[i]) return;
    changed = true;
    if (nodes[i]) nodes[i].outerHTML = html;
    else box.querySelector('.lib-heading').insertAdjacentHTML('beforebegin', html); // Continue watching appeared
  });
  drawn.cards = cards;
  drawn.parts = parts;
  if (!changed) return;
  restore();
  wireLibrary(box);
}
function wireLibrary(box) {
  for (const [id, key] of [['libtype', 'type'], ['libcat', 'category'], ['libsort', 'sort']]) {
    document.getElementById(id).onchange = (event) => {
      LIBF[key] = event.target.value;
      drawLibrary('filter');
      document.getElementById(id).focus();
    };
  }
  box.querySelectorAll('[data-f]').forEach((b) => {
    b.onclick = () => {
      const filter = b.dataset.f;
      LIBF.filter = filter;
      drawLibrary('filter');
      box.querySelector(`[data-f="${filter}"]`).focus();
    };
  });
}
let libraryRevision = 0, libraryLoadedAt = 0, librarySig = '';
async function loadAccountLib(refresh) {
  const revision = ++libraryRevision;
  const button = $('#librefresh');
  if (button) button.disabled = true;
  let timer;
  // A freshly paired player may still be syncing history. Display the first
  // saved titles as soon as the server returns them, independently of details.
  async function checkPreview() {
    if (revision !== libraryRevision || !button?.isConnected || SLIB?.items.length) return;
    const preview = await api('/api/account-library?preview=1').catch(() => null);
    if (revision !== libraryRevision || !button.isConnected) return;
    if (preview?.signedIn && preview.items.length) { SLIB = preview; drawLibrary(); }
    else timer = setTimeout(checkPreview, 1500);
  }
  if (!SLIB?.items.length) timer = setTimeout(checkPreview, 750);
  try {
    const library = await api(`/api/account-library${refresh ? '?refresh=1' : ''}`);
    if (revision !== libraryRevision) return;
    // The change feed wakes this page for every server change, not only for library ones. Rebuilding the whole
    // grid of posters is the most expensive thing this screen does, so skip it when the data is exactly the same.
    const sig = JSON.stringify(library);
    if (SLIB?.items.length && sig === librarySig) { libraryLoadedAt = Date.now(); return; }
    librarySig = sig;
    SLIB = library;
    libraryLoadedAt = Date.now();
    ++watchRevision; watchLoading = null;
    indexWatch(library.items);
    drawLibrary();
  } catch (e) {
    if (revision !== libraryRevision) return;
    const box = $('#libbody');
    if (!box) return;
    if (SLIB?.items.length) toast(e.message);
    else box.innerHTML = `<div class="empty"><h2>Couldn't load your library</h2><p class="muted">${esc(e.message)}</p></div>`;
  } finally {
    clearTimeout(timer);
    if (revision === libraryRevision) {
      ++libraryRevision;
      if (button) button.disabled = false;
    }
  }
}
route(/^\/library$/, async () => {
  window.titleSource = 'library';
  const categoryResponse = await api('/api/categories').catch(() => ({ categories: [] }));
  if (location.hash !== '#/library') return;
  LIB_CATS = categoryResponse.categories || [];
  if (!LIB_TYPES.some(([key]) => key === LIBF.type)) LIBF.type = 'all';
  if (LIBF.category !== 'all' && !LIB_CATS.some(category => category.id === LIBF.category)) LIBF.category = 'all';
  $('#app').innerHTML = `${pageHeader('My Library', { brand: true, action: `<button class="header-action" id="librefresh" aria-label="Refresh library" title="Refresh library">${ICON.refresh}</button>` })}<div class="page" id="libbody">${SLIB ? '' : '<div class="lgrid" aria-label="Loading library">' + '<div class="lcard sk"><div class="lc-img"></div></div>'.repeat(12) + '</div>'}</div>`;
  const refreshButton = $('#librefresh');
  refreshButton.onclick = () => { toast('Refreshing your library…'); loadAccountLib(true); };
  if (SLIB) {
    drawLibrary('enter');
    if (!forceLibraryRefresh && Date.now() - libraryLoadedAt < 120000) return;
  }
  const preview = await api('/api/account-library?preview=1');
  if (!refreshButton.isConnected) return;
  if (!preview.signedIn) { SLIB = null; refreshButton.hidden = true; $('#libbody').innerHTML = `<section class="welcome"><img class="welcome-logo" src="/icon-192.png" alt=""><h2>Your movies and series</h2><p>Pair this player with your AtlasMedia Server to see your library, resume shows, and find the next episode.</p><div class="row-actions"><a class="btn blue" href="#/setup">Get started</a><a class="btn grey" href="#/downloads">View downloads</a></div></section>`; return; }
  if (!SLIB && preview.items.length) { libraryLoadedAt = 0; SLIB = preview; drawLibrary(); }
  else if (!SLIB) $('#libbody').innerHTML = '<p class="muted" role="status">Syncing your library…</p>';
  const refresh = forceLibraryRefresh;
  forceLibraryRefresh = false;
  void loadAccountLib(refresh);
});

// ---------------------------------------------------------------- Title page
let titleSeason = {};
route(/^\/title\/(movie|series)\/(tt\d+)$/, async (type, id) => {
  $('#app').innerHTML = `<div class="mdetails"><div class="mtop"></div><p class="muted" style="padding:0 40px">${t('LOADING')}</p></div>`;
  const [detail] = await Promise.all([api(`/api/title/${type}/${id}`), loadLibrary().catch(() => {})]);
  let T = detail;
  if (location.hash !== `#/title/${type}/${id}`) return;
  drawTitle(T);
  pollTimer = setInterval(async () => {
    const busy = JSON.stringify(T).match(/"state":"(downloading|queued)"/);
    if (!busy || $('#app').inert) return;
    try { T = await api(`/api/title/${type}/${id}`); await loadLibrary(); if (location.hash === `#/title/${type}/${id}`) drawTitle(T); } catch { /* ignore */ }
  }, 2500);
});

// A person's name: a link to their page when TMDB knows them, plain text otherwise.
const personLink = (p) => (p.id ? `<a class="person-link" href="#/person/${encodeURIComponent(p.id)}">${esc(p.name)}</a>` : esc(p.name));
const initials = (name) => esc(String(name || '').split(/\s+/).map((w) => w[0]).slice(0, 2).join(''));

function creditsHtml(T) {
  const names = (label, list) => (list && list.length ? `<div class="credit"><b>${label}</b><span>${list.map(personLink).join(', ')}</span></div>` : '');
  let h = names(T.creators ? t('CREATORS') : t('DIRECTOR'), T.director) + names(t('WRITERS'), T.writers);
  const cast = T.cast || [];
  if (cast.length) {
    h += `<section class="cast"><h3>${t('CAST')}</h3><div class="scroller">${cast.map((p) => {
      const inner = `<span class="person-photo"><span class="avatar">${initials(p.name)}</span>${p.photo ? `<img src="${esc(p.photo)}" alt="" loading="lazy" onerror="this.remove()">` : ''}</span><b>${esc(p.name)}</b>${p.role ? `<span>${esc(p.role)}</span>` : ''}${p.episodes ? `<small>${esc(t('N_EPISODES', { n: p.episodes }))}</small>` : ''}`;
      return p.id ? `<a class="person" href="#/person/${encodeURIComponent(p.id)}" aria-label="${esc([p.name, p.role].filter(Boolean).join(', '))}">${inner}</a>` : `<div class="person">${inner}</div>`;
    }).join('')}</div></section>`;
  }
  return h;
}

// ---------------------------------------------------------------- Person page (cast and crew)
route(/^\/person\/(\d+)$/, async (id) => {
  const back = `<button class="back" aria-label="${t('BACK')}" onclick="history.length>1?history.back():location.hash='#/home'">${ICON.back}</button>`;
  $('#app').innerHTML = `<header class="top">${back}<div class="page-identity"><div class="page-heading"><h1>${t('LOADING')}</h1></div></div></header><div class="page person-page"></div>`;
  const p = await api(`/api/person/${encodeURIComponent(id)}`);
  if (location.hash !== `#/person/${id}`) return;
  const fmtDate = (d) => { try { return new Intl.DateTimeFormat(UI_LANG === 'el' ? 'el-GR' : undefined, { year: 'numeric', month: 'long', day: 'numeric' }).format(new Date(d)); } catch { return d; } };
  const facts = [p.knownFor && t('KNOWN_FOR_' + String(p.knownFor).toUpperCase()), p.born && `${t('BORN')} ${fmtDate(p.born)}${p.place ? ` · ${p.place}` : ''}`, p.died && `${t('DIED')} ${fmtDate(p.died)}`]
    .filter((f) => f && !/^KNOWN_FOR_/.test(f));
  const grid = (title, items) => (items && items.length ? `<section class="rowline"><h2>${esc(title)}</h2><div class="lgrid">${items.map(tile).join('')}</div></section>` : '');
  $('#app').innerHTML = `<header class="top">${back}<div class="page-identity"><div class="page-heading"><h1>${esc(p.name)}</h1>${facts.length ? `<p class="page-detail">${esc(facts.join(' · '))}</p>` : ''}</div></div></header>
    <div class="page person-page">
      <section class="person-intro">${p.photo ? `<img class="person-portrait" src="${esc(p.photo)}" alt="" onerror="this.remove()">` : `<span class="person-portrait avatar">${initials(p.name)}</span>`}
        <div class="person-bio"><div id="person-keep"></div>${p.bio ? `<p id="person-bio-text">${esc(p.bio)}</p><button class="inline-action" id="person-bio-more" hidden>${t('READ_MORE')}</button>` : ''}</div></section>
      ${grid(t('MOVIES'), p.movies)}${grid(t('SERIES'), p.series)}
      ${!(p.movies || []).length && !(p.series || []).length ? `<p class="muted">${t('NO_TITLES')}</p>` : ''}
    </div>`;
  void explore.personButton($('#person-keep'), { id: Number(id), name: p.name, photo: p.photo, role: /direct/i.test(p.knownFor || '') ? 'director' : 'actor' });
  const text = $('#person-bio-text'); const more = $('#person-bio-more');
  if (text && more && text.scrollHeight > text.clientHeight + 4) {
    more.hidden = false;
    more.onclick = () => { text.classList.toggle('open'); more.textContent = text.classList.contains('open') ? t('READ_LESS') : t('READ_MORE'); };
  }
});

async function addToCategory(T) {
  let categories;
  try { ({ categories } = await api('/api/categories')); } catch (e) { toast(e.message); return; }
  const custom = categories.filter(c => !c.builtIn);
  if (!custom.length) {
    sheet(`<h3>Add to category</h3><p class="muted">Create a category first, then add titles to it.</p>
      <a class="btn blue" href="#/categories">Create a category</a>`);
    return;
  }
  const current = new Set(T.categories || []);
  sheet(`<h3>${esc(T.name)}</h3><p class="muted small">Choose the categories this title belongs to.</p>
    <div class="set">${custom.map(c => `<button class="r" data-cat-pick="${esc(c.id)}"><span class="grow"><b>${esc(c.name)}</b><small>${esc(c.description || '')}</small></span>${current.has(c.id) ? ICON.ok : ICON.plus}</button>`).join('')}</div>
    <div class="row-actions"><a class="btn grey" href="#/categories">Manage categories</a></div>`);
  document.querySelectorAll('[data-cat-pick]').forEach(button => {
    button.onclick = async () => {
      const id = button.dataset.catPick;
      const add = !current.has(id);
      try {
        await api('/api/categories/title', { id, imdbId: T.id, add });
        if (add) current.add(id); else current.delete(id);
        T.categories = [...current];
        closeSheet();
        toast(add ? 'Added to category' : 'Removed from category');
      } catch (e) { toast(e.message); }
    };
  });
}

// ---------------------------------------------------------------- AtlasMedia Server: Watchlist, favorites, ratings
const SRV_TITLE = new Map(); // "type/id" -> { rating, favorite, watchlist }
const starText = (r) => (r == null ? '' : `${Number.isInteger(r) ? r : r.toFixed(1)}/10`);
function serverActs(T) {
  const st = SRV_TITLE.get(`${T.type}/${T.id}`) || {};
  return [
    `<button class="mact${st.watchlist ? ' on' : ''}" data-srv="watchlist" aria-pressed="${!!st.watchlist}">${ICON.bookmark}<span>${st.watchlist ? 'On Watchlist' : 'Watchlist'}</span></button>`,
    `<button class="mact${st.favorite ? ' on' : ''}" data-srv="favorite" aria-pressed="${!!st.favorite}">${ICON.heart}<span>${st.favorite ? 'Favorite' : 'Add to favorites'}</span></button>`,
    `<button class="mact${st.rating != null ? ' on' : ''}" data-srv="rate">${ICON.star}<span>${st.rating != null ? `Your rating ${starText(st.rating)}` : 'Rate'}</span></button>`,
  ];
}
function paintServerActs(T) {
  const st = SRV_TITLE.get(`${T.type}/${T.id}`) || {};
  const html = serverActs(T);
  ['watchlist', 'favorite', 'rate'].forEach((kind, i) => {
    const old = $(`#app [data-srv="${kind}"]`); if (!old) return;
    const tmp = document.createElement('div'); tmp.innerHTML = html[i];
    const fresh = tmp.firstElementChild;
    old.className = fresh.className; old.innerHTML = fresh.innerHTML;
    if (fresh.hasAttribute('aria-pressed')) old.setAttribute('aria-pressed', fresh.getAttribute('aria-pressed'));
  });
  return st;
}
function bindServerActs(T) {
  const key = `${T.type}/${T.id}`;
  const save = async (path, body, msg) => {
    try { SRV_TITLE.set(key, await api(path, { type: T.type, id: T.id, ...body })); paintServerActs(T); if (msg) toast(msg); }
    catch (e) { toast(e.message); }
  };
  $('#app [data-srv="watchlist"]')?.addEventListener('click', () => {
    const on = !SRV_TITLE.get(key)?.watchlist;
    save('/api/server/watchlist', { on, title: T.name, poster: T.poster }, on ? 'Added to your Watchlist' : 'Removed from your Watchlist');
  });
  $('#app [data-srv="favorite"]')?.addEventListener('click', () => {
    const on = !SRV_TITLE.get(key)?.favorite;
    save('/api/server/favorite', { on }, on ? 'Added to favorites' : 'Removed from favorites');
  });
  $('#app [data-srv="rate"]')?.addEventListener('click', () => rateSheet(T, (rating) =>
    save('/api/server/rate', { rating }, rating == null ? 'Rating removed' : `Rated ${starText(rating)}`).then(closeSheet)));
  loadServerActs(T);
}
function loadServerActs(T) {
  const key = `${T.type}/${T.id}`;
  api(`/api/server/title?type=${T.type}&id=${encodeURIComponent(T.id)}`)
    .then((st) => { SRV_TITLE.set(key, st); if (location.hash.includes(T.id)) paintServerActs(T); }).catch(() => {});
}
function rateSheet(T, done) {
  const cur = SRV_TITLE.get(`${T.type}/${T.id}`)?.rating;
  const pick = cur == null ? 0 : Math.round(cur);
  sheet(`<h3>Rate ${esc(T.name)}</h3><p class="sheet-copy muted">Kept on your AtlasMedia Server, for this profile only.${cur != null ? ` Current rating: ${starText(cur)}.` : ''}</p>
    <div class="rate-row" role="radiogroup" aria-label="Rating out of 10">${Array.from({ length: 10 }, (_, i) => i + 1).map((n) =>
      `<button class="rate-star${n <= pick ? ' on' : ''}" role="radio" aria-checked="${n === pick}" data-rate="${n}" aria-label="${n} out of 10">${ICON.star}<span>${n}</span></button>`).join('')}</div>
    ${cur != null ? `<button class="opt" data-rate-clear>${ICON.x}<span>Remove rating</span></button>` : ''}`);
  const stars = [...actionSheet.querySelectorAll('[data-rate]')];
  const light = (n) => stars.forEach((b) => b.classList.toggle('on', +b.dataset.rate <= n));
  stars.forEach((b) => {
    b.onclick = () => done(+b.dataset.rate);
    b.onfocus = b.onmouseenter = () => light(+b.dataset.rate);
  });
  actionSheet.querySelector('.rate-row').onmouseleave = () => light(pick);
  actionSheet.querySelector('[data-rate-clear]')?.addEventListener('click', () => done(null));
  (stars[Math.max(0, pick - 1)] || stars[0]).focus({ preventScroll: true });
}

// New-episode notifications from the server: a bell on Home with the unread count.
async function paintBell() {
  const bell = $('#notif-bell'); if (!bell) return;
  try {
    const { unreadCount } = await api('/api/server/notifications?unread=true');
    if (!bell.isConnected) return;
    bell.hidden = false;
    bell.querySelector('.count')?.remove();
    if (unreadCount) bell.insertAdjacentHTML('beforeend', `<b class="count">${unreadCount > 99 ? '99+' : unreadCount}</b>`);
    bell.setAttribute('aria-label', unreadCount ? `Notifications, ${unreadCount} new` : 'Notifications');
  } catch { /* not paired, or the server is away: no bell */ }
}
async function notificationsSheet() {
  let data;
  try { data = await api('/api/server/notifications'); } catch (e) { toast(e.message); return; }
  const when = new Intl.DateTimeFormat(undefined, { month: 'short', day: 'numeric' });
  const list = data.notifications || [];
  sheet(`<h3>New episodes</h3>${list.length ? `<div class="notif-list">${list.map((n) => `<button class="opt notif${n.readAt ? '' : ' unread'}" data-notif="${esc(n.id)}" data-show="${esc(n.imdbId || '')}">${ICON.bell}<span>${esc(n.title || '')}<span class="sub">${esc([n.message || code(n.season, n.episode), when.format(new Date(n.createdAt))].join(' · '))}</span></span></button>`).join('')}</div>
      ${data.unreadCount ? `<button class="opt" data-read-all>${ICON.ok}<span>Mark all as read</span></button>` : ''}`
    : '<p class="sheet-copy muted">Nothing new. New episodes of series in your library show up here.</p>'}`);
  actionSheet.querySelectorAll('[data-notif]').forEach((b) => {
    b.onclick = async () => {
      api('/api/server/notifications/read', { id: b.dataset.notif }).then(paintBell).catch(() => {});
      if (b.dataset.show) { closeSheet(); location.hash = `#/title/series/${b.dataset.show}`; }
      else b.classList.remove('unread');
    };
  });
  actionSheet.querySelector('[data-read-all]')?.addEventListener('click', async () => {
    try { await api('/api/server/notifications/read', {}); closeSheet(); paintBell(); toast('All caught up'); } catch (e) { toast(e.message); }
  });
}

// The server reported a change (another device, the web console) or the change feed reconnected, which happens every
// time a player closes: update what is on screen, without rebuilding pages whose data is the same.
window.serverChanged = () => {
  void explore.refresh();
  ++libraryRevision;
  libraryLoadedAt = 0;
  // The open title keeps its buttons until the new state arrives.
  const open = titleShown && `${titleShown.type}/${titleShown.id}`;
  for (const key of [...SRV_TITLE.keys()]) if (key !== open) SRV_TITLE.delete(key);
  if (location.hash === '#/library' && actionSheet.hidden) {
    void loadAccountLib(false);
    return;
  }
  loadWatchMarks(true); // My Library keeps its posters and checks for changes when it is opened
  if (!actionSheet.hidden) return;
  if (/^#\/(home)?$/.test(location.hash || '#/')) void syncHome();
  else if (location.hash.startsWith('#/title/')) void syncTitle();
};

function drawTitle(T) {
  const scrollY = window.scrollY;
  const bg = T.background || T.poster || '';
  setAmbient(bg);
  const watchedMovie = T.watch?.status === 'watched';
  // Details: full-screen artwork behind, details on the left, seasons and episodes on the right.
  let html = `<div class="mbg">${bg ? `<img src="${esc(bg)}" alt="" onerror="this.src!=='${esc(T.poster || '')}'&&'${esc(T.poster || '')}'?this.src='${esc(T.poster || '')}':this.remove()">` : ''}</div>
    <div class="mdetails${T.type === 'series' ? ' has-episodes' : ''}"><div class="mtop"><button class="back" aria-label="${t('BACK')}" onclick="window.backFromDetails()">${ICON.back}</button></div><div class="mcols"><section class="mleft tpage">`;
  html += `<h1 class="mtitle">${T.logo ? `<img class="mlogo" src="${esc(T.logo)}" alt="${esc(T.name)}" onerror="this.replaceWith(document.createTextNode(this.alt))">` : esc(T.name)}</h1>`;
  html += `<div class="metaline">${T.runtime ? `<span>${esc(T.runtime)}</span>` : ''}${T.year ? `<span>${esc(T.year)}</span>` : ''}${T.rating ? `<span class="imdb"><b>IMDb</b>${esc(T.rating)}</span>` : ''}${T.online ? '' : `<span class="pill">${t('OFFLINE')}</span>`}${watchedMovie ? `<span class="pill seen">${ICON.ok} ${t('WATCHED')}</span>` : T.watch && T.watch.status === 'progress' ? `<span class="pill">${t('PCT_WATCHED', { n: T.watch.pct })}</span>` : ''}${T.type === 'series' && T.watchedCount ? `<span class="pill seen">${t('N_WATCHED', { n: T.watchedCount })}</span>` : ''}</div>`;
  if ((T.genres || []).length) html += `<div class="mgenres">${T.genres.slice(0, 4).map((g) => `<span>${esc(g)}</span>`).join('')}</div>`;
  html += `<p class="desc">${esc(T.description)}</p>`;

  // Round actions: Library, Trailer, Watched, Dismiss.
  const acts = [];
  if (LIB?.settings.signedIn) {
    acts.push(`<button class="mact${T.saved ? ' on' : ''}" data-library-action="${T.saved ? 'remove' : 'add'}">${T.saved ? ICON.ok : ICON.plus}<span>${T.saved ? t('IN_LIBRARY') : t('ADD_TO_LIBRARY')}</span></button>`);
  }
  acts.push(`<button class="mact" data-category-add="${T.id}">${ICON.plus}<span>Add to category</span></button>`);
  if (T.trailer) acts.push(`<button class="mact" data-trailer="${esc(T.trailer)}">${ICON.film}<span>${t('TRAILER')}</span></button>`);
  if (LIB?.settings.signedIn && T.type === 'movie') acts.push(`<button class="mact${watchedMovie ? ' on' : ''}" data-library-action="${watchedMovie ? 'unwatched' : 'watched'}">${ICON.eye}<span>${watchedMovie ? t('MARK_UNWATCHED') : t('MARK_WATCHED')}</span></button>`);
  if (LIB?.settings.signedIn && T.canDismiss) acts.push(`<button class="mact" data-library-action="dismiss">${ICON.x}<span>${t('DISMISS')}</span></button>`);
  if (LIB?.settings.signedIn) acts.push(...serverActs(T));

  if (T.type === 'movie') {
    const d = T.download;
    html += '<div class="mplay">';
    if (d.state === 'downloaded') {
      const p = progressOf(T.id);
      const resume = p && p.dur && !p.finished && p.pos > 30;
      html += `<a class="btn primary" href="#/play/${T.id}">${ICON.play}${resume ? t('RESUME') : t('PLAY')}</a>`;
    } else if (APP && T.online) {
      html += `<button class="btn primary" data-play-online="${T.id}">${ICON.play} ${t('PLAY_NOW')}</button><button class="btn grey" data-choose-online="${T.id}">${t('CHOOSE_STREAM')}</button>`;
    }
    html += '</div>';
    if (acts.length) html += `<div class="macts">${acts.join('')}</div>`;
    html += '<div class="mdownload">';
    if (d.state === 'downloaded') {
      html += `<button class="btn grey" data-local="${T.id}">${ICON.check} ${t('DOWNLOADED')} · ${fmt(d.size)}</button>`;
    } else if (['downloading', 'queued', 'paused'].includes(d.state)) {
      html += `<button class="btn grey" data-job="${d.jobId}" data-status="${d.state}">${ring(d.pct, d.state)} ${d.state === 'queued' ? t('WAITING_DOWNLOAD') : d.state === 'paused' ? `${t('PAUSED')} · ${d.pct}%` : `${t('DOWNLOADING')} ${d.pct}%`}</button>`;
    } else if (T.online) {
      html += `<button class="btn grey" data-get="${T.id}" data-type="movie">${ICON.down} ${t('DOWNLOAD')}</button><button class="btn grey" data-pick="${T.id}" data-type="movie">${ICON.hd} ${t('CHOOSE_QUALITY')}</button>
        ${d.state === 'error' ? `<p class="small" style="color:#ff6b6b">${esc(d.error)}</p>` : ''}`;
    }
    html += '</div>';
    if (LIB?.disk && T.online && d.state !== 'downloaded') html += storageAvailable(LIB.disk);
    html += creditsHtml(T);
    html += '</section>';
  } else {
    // One button for the next episode, so a series starts without scrolling through the list.
    const nextId = T.upNext || (T.seasons || []).flatMap((s) => s.episodes).find((e) => !e.upcoming && e.season > 0)?.id;
    if (nextId) {
      const [, ns, ne] = nextId.split(':');
      const nextLocal = findLocal(nextId) && findLocal(nextId).item;
      const np = progressOf(nextId);
      const label = `${np && np.dur && !np.finished && np.pos > 30 ? t('RESUME') : t('PLAY')} ${code(ns, ne)}`;
      if (nextLocal) html += `<div class="mplay"><a class="btn primary" href="#/play/${nextId}">${ICON.play} ${label}</a></div>`;
      else if (APP && T.online) html += `<div class="mplay"><button class="btn primary" data-play-online="${nextId}">${ICON.play} ${label}</button><button class="btn grey" data-choose-online="${nextId}">${t('CHOOSE_STREAM')}</button></div>`;
    }
    if (acts.length) html += `<div class="macts">${acts.join('')}</div>`;
    html += creditsHtml(T);
    html += '</section><aside class="mright">';
    const seasons = T.seasons || [];
    if (!seasons.length) html += `<p class="muted">${t('NO_EPISODES')}</p>`;
    else {
      const upS = T.upNext ? +T.upNext.split(':')[1] : null;
      const cur = titleSeason[T.id] ?? (upS && seasons.some((s) => s.season === upS) ? upS : (seasons.find((s) => s.season > 0) || seasons[0]).season);
      const S = seasons.find((s) => s.season === cur) || seasons[0];
      const idx = seasons.indexOf(S);
      const todo = S.episodes.filter((e) => !e.upcoming && e.download.state === 'none' && !e.watched).length;
      const seen = S.episodes.filter((e) => e.watched).length;
      const airedEps = S.episodes.filter((e) => !e.upcoming); const seasonSeen = airedEps.length > 0 && airedEps.every((e) => e.watched);
      const seasonName = (s) => (s.season === 0 ? t('SPECIALS') : t('SEASON_N', { n: s.season }));
      html += `<div class="season-bar"><button class="season-step" data-season-step="-1" aria-label="${t('PREVIOUS_SEASON')}" ${idx <= 0 ? 'disabled' : ''}>${ICON.back}</button>
        <select id="season" aria-label="${t('SEASON')}">${seasons.map((s) => `<option value="${s.season}" ${s.season === S.season ? 'selected' : ''}>${seasonName(s)}</option>`).join('')}</select>
        <button class="season-step" data-season-step="1" aria-label="${t('NEXT_SEASON')}" ${idx >= seasons.length - 1 ? 'disabled' : ''}>${ICON.chev}</button></div>
        <div class="season-tools">${LIB?.settings.signedIn && airedEps.length ? `<button class="chip" data-season-watch="${S.season}" data-all="${seasonSeen}">${ICON.eye} ${seasonSeen ? t('MARK_SEASON_UNWATCHED') : t('MARK_SEASON_WATCHED')}</button>` : ''}
        ${T.online && todo ? `<button class="chip" data-season="${S.season}">${ICON.down} ${seen ? t('DOWNLOAD_UNWATCHED', { n: todo }) : t('DOWNLOAD_SEASON', { n: todo })}</button>` : ''}</div><div class="eplist">`;
      for (const e of S.episodes) {
        const local = findLocal(e.id);
        const p = progressOf(e.id);
        const thumb = local && local.item.thumb ? mediaUrl(local.item.thumb) : e.thumbnail;
        const playable = e.download.state === 'downloaded';
        const onlinePlay = !playable && !e.upcoming && APP && T.online;
        const open = playable ? `a href="#/play/${e.id}"` : onlinePlay ? `button data-play-online="${e.id}" aria-label="${t('PLAY_NOW')}: ${esc(e.title)}"` : 'div';
        const close = playable ? 'a' : onlinePlay ? 'button' : 'div';
        html += `<div class="ep${e.upcoming ? ' upcoming' : ''}${e.watched ? ' seen' : ''}${T.upNext === e.id ? ' upnext' : ''}">
          <${open} class="thumb">${thumb ? `<img src="${esc(thumb)}" alt="" loading="lazy" onerror="this.remove()">` : ''}${playable || onlinePlay ? `<div class="play"><span>${ICON.play}</span></div>` : ''}${p && p.dur ? `<div class="prog"><i style="width:${Math.min(100, (p.pos / p.dur) * 100)}%"></i></div>` : ''}</${close}>
          <div class="t"><b>${e.episode}. ${esc(e.title)}</b><span class="muted small">${T.upNext === e.id ? `<span class="tag next">${t('UP_NEXT')}</span> ` : ''}${e.watched ? `<span class="tag seen">${ICON.ok} ${t('WATCHED')}</span> ` : e.pct ? `<span class="tag">${t('PCT_WATCHED', { n: e.pct })}</span> ` : ''}${e.upcoming ? t('COMING_ON', { date: esc((e.released || '').slice(0, 10)) }) : playable ? fmt(e.download.size) : esc((e.released || '').slice(0, 10))}</span><div class="o">${esc(e.overview)}</div>
          ${!e.upcoming ? `<span class="episode-actions">
            ${APP && T.online ? `<button class="chip" data-choose-online="${e.id}">${t('CHOOSE_STREAM')}</button>` : ''}
            ${LIB?.settings.signedIn ? `<button class="chip" data-watch-episode="${e.id}" data-watched="${e.watched === true}">${e.watched ? t('MARK_UNWATCHED') : t('MARK_WATCHED')}</button>` : ''}
            </span>` : ''}</div>
          ${e.upcoming ? '<span class="dl"></span>' : `<button class="epdl" aria-label="${t('DOWNLOAD_OPTIONS_FOR', { name: esc(e.title) })}" data-ep="${e.id}" data-state="${e.download.state}" data-job="${e.download.jobId || ''}">${dlIcon(e.download)}</button>`}
        </div>`;
      }
      html += '</div>';
    }
    html += '</aside>';
  }
  html += `</div></div>`;
  if (APP && T.online) prefetchStreams(T.type, T.type === 'movie' ? T.id : T.upNext);
  titleShown = T; titleSig = titleSignature(T);
  const restore = navigation.remember($('#app'));
  $('#app').innerHTML = html;
  restore();
  window.scrollTo(0, scrollY);
  // Open the episode panel at the next episode to watch.
  const panel = $('.mright'); const upnext = panel && panel.querySelector('.ep.upnext');
  if (panel && upnext && !drawTitle.scrolled?.[T.id]) { (drawTitle.scrolled ||= {})[T.id] = true; panel.scrollTop = Math.max(0, upnext.offsetTop - 120); }

  $('#app').querySelectorAll('[data-library-action]').forEach((button) => { button.onclick = () => changeLibrary(T.id, T.type, button.dataset.libraryAction); });
  if (LIB?.settings.signedIn) bindServerActs(T);
  $('#app').querySelectorAll('[data-category-add]').forEach((button) => { button.onclick = () => addToCategory(T); });
  $('#app').querySelectorAll('[data-watch-episode]').forEach((button) => { button.onclick = () => changeLibrary(button.dataset.watchEpisode, 'series', button.dataset.watched === 'true' ? 'unwatched' : 'watched'); });
  $('#app').querySelectorAll('[data-play-online]').forEach((button) => { button.onclick = () => playOnline(T.type, button.dataset.playOnline); });
  $('#app').querySelectorAll('[data-choose-online]').forEach((button) => { button.onclick = () => playOnline(T.type, button.dataset.chooseOnline, true); });
  const sel = $('#season');
  if (sel) sel.onchange = () => { titleSeason[T.id] = +sel.value; drawTitle(T); };
  document.querySelectorAll('[data-season-step]').forEach((b) => {
    b.onclick = () => { const i = sel.selectedIndex + +b.dataset.seasonStep; if (i < 0 || i >= sel.options.length) return; titleSeason[T.id] = +sel.options[i].value; drawTitle(T); requestAnimationFrame(() => $(`[data-season-step="${b.dataset.seasonStep}"]`)?.focus()); };
  });
  document.querySelectorAll('[data-trailer]').forEach((b) => {
    b.onclick = () => { if (APP && window.Android.openTrailer) window.Android.openTrailer(b.dataset.trailer); else window.open(`https://www.youtube.com/watch?v=${b.dataset.trailer}`, '_blank', 'noopener'); };
  });
  document.querySelectorAll('[data-season-watch]').forEach((b) => {
    b.onclick = () => changeLibrary(T.id, 'series', b.dataset.all === 'true' ? 'season-unwatched' : 'season-watched', { season: +b.dataset.seasonWatch });
  });
  document.querySelectorAll('[data-get]').forEach((b) => { b.onclick = () => startDownload(b.dataset.type, b.dataset.get, T); });
  document.querySelectorAll('[data-pick]').forEach((b) => { b.onclick = () => pickStream(b.dataset.type, b.dataset.pick, T); });
  document.querySelectorAll('.mdetails [data-local]').forEach((b) => { b.onclick = () => localMenu(b.dataset.local); });
  document.querySelectorAll('.mdetails [data-job]:not(.epdl)').forEach((b) => { b.onclick = () => jobMenu(b.dataset.job, b.dataset.status, T.name); });
  document.querySelectorAll('[data-season]').forEach((b) => {
    b.onclick = async () => {
      b.disabled = true;
      try { const r = await api('/api/get-season', { imdbId: T.id, season: +b.dataset.season }); toast(`Downloading ${r.queued} episode${r.queued === 1 ? '' : 's'}`); setTimeout(() => refreshTitle(T), 1500); } catch (e) { toast(e.message); b.disabled = false; }
    };
  });
  document.querySelectorAll('.epdl').forEach((b) => {
    b.onclick = () => {
      const st = b.dataset.state; const id = b.dataset.ep;
      const [, s, e] = id.split(':');
      if (st === 'downloaded') return localMenu(id);
      if (['downloading', 'queued', 'paused', 'error'].includes(st) && b.dataset.job) {
        if (st === 'error') {
          return sheet(`<h3>${code(s, e)}</h3><button class="opt" data-a="retry">${ICON.down}<span>Try again</span></button><button class="opt" data-a="pick">${ICON.hd}<span>Choose another stream</span></button><button class="opt" data-a="cancel">${ICON.x}<span>Remove</span></button>`),
          document.querySelectorAll('#sheet [data-a]').forEach((o) => {
            o.onclick = async () => { closeSheet(); if (o.dataset.a === 'pick') return pickStream('series', id, T); await api(`/api/jobs/${b.dataset.job}/${o.dataset.a === 'retry' ? 'resume' : 'cancel'}`, {}); refreshTitle(T); };
          });
        }
        return jobMenu(b.dataset.job, st, `${T.name} · ${code(s, e)}`);
      }
      sheet(`<h3>${esc(T.name)} · ${code(s, e)}</h3><button class="opt" data-a="get">${ICON.down}<span>Download<span class="sub">Best match for your quality setting</span></span></button><button class="opt" data-a="pick">${ICON.hd}<span>Choose quality…</span></button>`);
      document.querySelectorAll('#sheet [data-a]').forEach((o) => {
        o.onclick = () => { closeSheet(); if (o.dataset.a === 'get') startDownload('series', id, T); else pickStream('series', id, T); };
      });
    };
  });
}

// Everything the title page shows. Free disk space and other titles are left out on purpose.
let titleShown = null, titleSig = '';
const titleSignature = (T) => JSON.stringify([T, LIB?.settings, LIB?.library?.find((x) => x.id === T.id),
  Object.entries(LIB?.progress || {}).filter(([key]) => key.split(':')[0] === T.id)]);

// Runs one update at a time; calls that arrive meanwhile share a single repeat.
function coalesce(run) {
  let busy = null, again = false;
  return () => {
    if (busy) { again = true; return busy; }
    busy = (async () => { do { again = false; await run(); } while (again); })()
      .catch(() => { /* keep what is on screen */ }).finally(() => { busy = null; });
    return busy;
  };
}
// Back from the player, or a change on the server: update the open title page in place, and only if it is different.
const syncTitle = coalesce(async () => {
  const T = titleShown, page = location.hash;
  if (!T || page !== `#/title/${T.type}/${T.id}` || !$('#app .mtitle')) {
    if ($('#retry-page')) await render(); // otherwise the page is still loading fresh data
    return;
  }
  const [N] = await Promise.all([api(`/api/title/${T.type}/${T.id}`), loadLibrary()]);
  if (location.hash !== page || titleShown !== T || !$('#sheet').hidden) return;
  if (titleSignature(N) === titleSig) { if (LIB?.settings.signedIn) loadServerActs(T); return; }
  for (const key of Object.keys(T)) if (!(key in N)) delete T[key];
  drawTitle(Object.assign(T, N));
});
const syncHome = coalesce(fillHome);

async function refreshTitle(T) {
  try { const N = await api(`/api/title/${T.type}/${T.id}`); await loadLibrary(); if (location.hash === `#/title/${T.type}/${T.id}`) { Object.assign(T, N); drawTitle(T); } } catch { /* ignore */ }
}

async function startDownload(type, id, T) {
  const current = location.hash;
  const disk = (await api('/api/library').catch(() => ({}))).disk;
  if (location.hash !== current) return;
  sheet(`<h3>Download to this device?</h3><div class="sheet-copy">${storageAvailable(disk)}</div><button class="opt" id="confirm-download">${ICON.down}<span>Start download</span></button>`);
  $('#confirm-download').onclick = () => {
    closeSheet();
    queueDownload(type, id, T);
  };
}

async function queueDownload(type, id, T) {
  toast('Finding the best stream…');
  try {
    const r = await api('/api/get', { type, id });
    if (r.already === 'downloaded') toast('Already downloaded');
    else if (r.already === 'queued') toast('Already downloading');
    else toast(`Downloading${r.picked && r.picked.res ? ` in ${r.picked.res}` : ''}${r.picked && r.picked.size ? ` · ${fmt(r.picked.size)}` : ''}`);
    refreshTitle(T);
  } catch (e) {
    if (e.message.length > 60) sheet(`<h3>Couldn't start the download</h3><p class="muted" style="padding:0 20px">${esc(e.message)}</p><button class="opt" data-a="pick">${ICON.hd}<span>Choose quality<span class="sub">See every stream your sources returned</span></span></button>`), (document.querySelector('#sheet [data-a="pick"]') || {}).onclick = () => { closeSheet(); pickStream(type, id, T); };
    else toast(e.message);
  }
}

async function pickStream(type, id, T) {
  const page = location.hash;
  sheet('<h3>Choose quality</h3><p class="sheet-copy muted">Loading streams…</p>');
  const loading = actionSheet.lastElementChild;
  const current = () => location.hash === page && !actionSheet.hidden && actionSheet.lastElementChild === loading;
  try {
    const [{ streams, errors, audioPolicy, rules }, { disk }] = await Promise.all([
      api(`/api/streams/${type}/${id}`), api('/api/library').catch(() => ({}))
    ]);
    if (!current()) return;
    const permitted = streams.filter((stream) => stream.audioAllowed !== false);
    if (!permitted.length) {
      const reason = streams.length ? `No streams list ${audioPolicy || 'your preferred'} audio. You can change your audio preference in Settings.`
        : errors.join(' · ') || 'Your sources returned no direct links for this title.';
      sheet(`<h3>No downloadable streams</h3><p class="sheet-copy muted">${esc(reason)}</p>`);
      return;
    }
    showStreamPicker({
      heading: 'Choose quality', streams: permitted, audioPolicy, disk, rules,
      async choose(cid) {
        try {
          await api('/api/get', { type, id, cid });
          toast('Download started');
          refreshTitle(T);
        } catch (error) { toast(error.message); }
      }
    });
  } catch (error) {
    if (current()) sheet(`<h3>Couldn’t load streams</h3><p class="sheet-copy muted">${esc(error.message)}</p>`);
  }
}

// ---------------------------------------------------------------- Player
// Deep link from the Google TV row, Home Assistant or adb: play straight away, with the title page behind the player.
route(/^\/launch\/(movie|series)\/(tt\d+(?::\d+:\d+)?)$/, async (type, id) => {
  const lib = await loadLibrary().catch(() => null);
  window.titleSource ||= 'home';
  showTitleBehindPlayer(type, id, true);
  // Let the page change first (it closes any open sheet), then start playback; on a cold start this used to be lost.
  await new Promise((resolve) => setTimeout(resolve, 800));
  const local = !!lib?.library?.some((t) => t.id === id || (t.episodes || []).some((e) => e.id === id));
  playDirect(type, id, local);
});
route(/^\/play\/(tt\d+(?::\d+:\d+)?)$/, async (id) => {
  if (APP) { showTitleBehindPlayer(null, id, true); window.Android.play(id); return; }
  await loadLibrary();
  const f = findLocal(id);
  if (!f) { toast('Not downloaded'); history.back(); return; }
  const { title: T, item } = f;
  const name = item.episode ? `${T.name} · ${code(item.season, item.episode)}${item.title ? ` · ${item.title}` : ''}` : T.name;
  const tracks = (item.subs || []).map((s, i) => `<track kind="subtitles" src="${vttUrl(s.path)}" srclang="${s.lang === 'ell' ? 'el' : s.lang.slice(0, 2)}" label="${esc(LANGS[s.lang] || s.code)}${i ? ` ${i + 1}` : ''}" ${i === 0 ? 'default' : ''}>`).join('');
  let nextId = null;
  if (item.episode) {
    const eps = T.episodes.slice().sort((a, b) => a.season - b.season || a.episode - b.episode);
    const i = eps.findIndex((e) => e.id === id);
    if (eps[i + 1]) nextId = eps[i + 1].id;
  }
  $('#app').innerHTML = `<div id="player"><div class="pbar"><button class="back" aria-label="Back to title" id="pback">${ICON.back}</button><div class="ttl">${esc(name)}</div></div>
    <video id="v" src="${mediaUrl(item.path)}" controls autoplay playsinline preload="auto">${tracks}</video><div class="next" id="next" hidden></div></div>`;
  const v = $('#v'); const P = $('#player');
  const exit = () => { saveProgress(true); if (document.fullscreenElement) document.exitFullscreen().catch(() => {}); history.length > 1 ? history.back() : (location.hash = '#/downloads'); };
  $('#pback').onclick = exit;
  try { await P.requestFullscreen(); screen.orientation && screen.orientation.lock && screen.orientation.lock('landscape').catch(() => {}); } catch { /* needs gesture */ }

  const prog = progressOf(id);
  v.addEventListener('loadedmetadata', () => {
    if (prog && prog.pos > 30 && !prog.finished && prog.pos < v.duration - 20) v.currentTime = prog.pos;
    if (v.textTracks[0]) v.textTracks[0].mode = 'showing';
    setTimeout(() => { if (v.videoWidth === 0 && !v.error) showPlayErr('This video format can\'t be shown by the built-in player (only the audio plays).'); }, 2500);
  });
  let lastSave = 0;
  function saveProgress(force) {
    if (!v.duration || !Number.isFinite(v.duration)) return;
    if (!force && Date.now() - lastSave < 5000) return;
    lastSave = Date.now();
    api('/api/progress', { id, pos: v.currentTime, dur: v.duration }).catch(() => {});
  }
  v.addEventListener('timeupdate', () => {
    saveProgress(false);
    const left = v.duration - v.currentTime;
    const nx = $('#next');
    if (nextId && left < 40 && nx.hidden) { nx.hidden = false; nx.innerHTML = `<button class="btn white">${ICON.play} Next episode</button>`; nx.firstChild.onclick = () => { saveProgress(true); location.replace(`#/play/${nextId}`); }; }
    if (left >= 40 && !nx.hidden) nx.hidden = true;
  });
  v.addEventListener('pause', () => saveProgress(true));
  v.addEventListener('ended', () => { saveProgress(true); if (nextId) location.replace(`#/play/${nextId}`); });
  v.addEventListener('error', () => showPlayErr('This file\'s format isn\'t supported by the built-in player.'));
  let idle;
  const wake = () => { P.classList.remove('idle'); clearTimeout(idle); idle = setTimeout(() => P.classList.add('idle'), 3000); };
  P.addEventListener('pointermove', wake); P.addEventListener('touchstart', wake); wake();
  window.addEventListener('hashchange', () => saveProgress(true), { once: true });

  function showPlayErr(msg) {
    if ($('.perr')) return;
    P.insertAdjacentHTML('beforeend', `<div class="perr"><h2>Can't play here</h2><p class="muted">${esc(msg)}<br>VLC plays every format and loads your subtitles.</p>
      <a class="btn white" href="${vlcIntent(item)}">${ICON.vlc} Open in VLC</a>
      <a class="btn grey" href="https://play.google.com/store/apps/details?id=org.videolan.vlc">Get VLC (free)</a>
      <button class="linkbtn" id="perrback">Back</button></div>`);
    $('#perrback').onclick = exit;
  }
});

// ---------------------------------------------------------------- My Apps (4.1)
// Other Android apps (e.g. Greek TV Lite) added in Settings › My Apps, opened from here.
// Hidden apps appear only after the 4-digit PIN; they lock again when you leave these pages or AtlasMedia Player.
ICON.apps = '<svg viewBox="0 0 24 24"><rect x="4" y="4" width="6.5" height="6.5" rx="1.5"/><rect x="13.5" y="4" width="6.5" height="6.5" rx="1.5"/><rect x="4" y="13.5" width="6.5" height="6.5" rx="1.5"/><rect x="13.5" y="13.5" width="6.5" height="6.5" rx="1.5"/></svg>';
ICON.up = '<svg viewBox="0 0 24 24"><path d="M12 19V5m-6 6 6-6 6 6"/></svg>';
ICON.downArrow = '<svg viewBox="0 0 24 24"><path d="M12 5v14m-6-6 6 6 6-6"/></svg>';
ICON.lock = '<svg viewBox="0 0 24 24"><rect x="5" y="11" width="14" height="10" rx="2"/><path d="M8 11V8a4 4 0 018 0v3"/></svg>';
ICON.unlock = '<svg viewBox="0 0 24 24"><rect x="5" y="11" width="14" height="10" rx="2"/><path d="M8 11V8a4 4 0 017.5-2"/></svg>';
ICON.eyeOff = '<svg viewBox="0 0 24 24"><path d="M3 3l18 18M10.6 5.1A10 10 0 0112 5c6.4 0 10 7 10 7a17 17 0 01-3.2 4.1M6.6 6.6C3.9 8.3 2 12 2 12s3.6 7 10 7a9.6 9.6 0 004.4-1.1M9.9 9.9a3 3 0 004.2 4.2"/></svg>';
ICON.restart = '<svg viewBox="0 0 24 24" style="width:36px;height:36px;fill:none;stroke:currentColor;stroke-width:2"><path d="M20 11a8 8 0 10-2.3 5.7M20 4v7h-7"/></svg>';
ICON.power = '<svg viewBox="0 0 24 24" style="width:36px;height:36px;fill:none;stroke:currentColor;stroke-width:2"><path d="M12 3v9M7.5 6.5a7.5 7.5 0 109 0"/></svg>';
ICON.playStore = '<svg viewBox="0 0 24 24" style="width:36px;height:36px;fill:none;stroke:currentColor;stroke-width:1.8"><path d="M5 4.5l10.5 7.5L5 19.5z"/><path d="M5 4.5l8.5 8.5M5 19.5l8.5-8.5"/></svg>';

let APPS_TOKEN = null;   // unlock token while hidden apps are shown
const appsQuery = () => (APPS_TOKEN ? `?token=${encodeURIComponent(APPS_TOKEN)}` : '');
const appIcon = (pkg) => `/api/apps/icon/${encodeURIComponent(pkg)}.png${appsQuery()}`;
const appIconHtml = (pkg, cls = '') => `<span class="app-icon ${cls}"><img src="${appIcon(pkg)}" alt="" onerror="this.remove()"></span>`;
let focusAppsTab = false;
function manageApps() { settingsTab = 'apps'; focusAppsTab = true; location.hash = '#/settings'; }

function lockApps() {
  if (!APPS_TOKEN) return;
  api('/api/apps/lock', { token: APPS_TOKEN }).catch(() => {});
  APPS_TOKEN = null;
}
/** Called by the app when AtlasMedia Player leaves the screen: hide the hidden apps again. */
window.appsRelock = () => {
  if (!APPS_TOKEN) return;
  APPS_TOKEN = null;
  closeSheet();
  if (location.hash === '#/apps') render();
  else if (location.hash === '#/settings' && settingsTab === 'apps') drawAppsSettings();
};
window.addEventListener('hashchange', () => { if (!['#/apps', '#/settings'].includes(location.hash)) lockApps(); });

// ---- 4-digit PIN pad (touch, remote D-pad, or the remote's / keyboard's number keys)
let pinKeys = null;
actionSheet.addEventListener('keydown', (event) => {
  if (!pinKeys || !$('.pin-pad', actionSheet)) return;
  if (/^\d$/.test(event.key)) { event.preventDefault(); pinKeys.press(event.key); }
  else if (event.key === 'Backspace') { event.preventDefault(); pinKeys.back(); }
});
function pinPad({ title, note = '', onPin }) {
  let digits = '';
  let busy = false;
  sheet(`<h3>${esc(title)}</h3>${note ? `<p class="muted small pin-note">${esc(note)}</p>` : ''}
    <div class="pin-dots" aria-hidden="true">${'<span></span>'.repeat(4)}</div><p class="pin-error" role="alert"></p>
    <div class="pin-pad">${[1, 2, 3, 4, 5, 6, 7, 8, 9].map((n) => `<button class="pin-key" data-d="${n}">${n}</button>`).join('')}
      <button class="pin-key" data-back aria-label="${esc(t('APPS_PIN_DELETE'))}">⌫</button><button class="pin-key" data-d="0">0</button>
      <button class="pin-key" data-cancel aria-label="${esc(t('APPS_PIN_CANCEL'))}">${ICON.x}</button></div>`);
  const dots = [...actionSheet.querySelectorAll('.pin-dots span')];
  const error = $('.pin-error', actionSheet);
  const draw = () => dots.forEach((dot, i) => dot.classList.toggle('on', i < digits.length));
  const back = () => { if (!busy) { digits = digits.slice(0, -1); draw(); } };
  const press = async (d) => {
    if (busy || digits.length >= 4) return;
    digits += d; draw(); error.textContent = '';
    if (digits.length < 4) return;
    busy = true;
    try { await onPin(digits); }
    catch (e) { error.textContent = e.message; digits = ''; draw(); }
    busy = false;
  };
  pinKeys = { press, back };
  actionSheet.querySelectorAll('[data-d]').forEach((b) => { b.onclick = () => press(b.dataset.d); });
  $('[data-back]', actionSheet).onclick = back;
  $('[data-cancel]', actionSheet).onclick = closeSheet;
  $('[data-d="1"]', actionSheet).focus({ preventScroll: true });
}
/** Ask for the PIN, unlock, then run [after]. */
function unlockApps(after) {
  pinPad({ title: t('APPS_ENTER_PIN'), onPin: async (pin) => {
    const { token } = await api('/api/apps/unlock', { pin });
    APPS_TOKEN = token; closeSheet(); after?.();
  } });
}
/** New PIN, typed twice. */
function choosePin(after) {
  pinPad({ title: t('APPS_NEW_PIN'), note: t('APPS_NEW_PIN_DESC'), onPin: async (first) => {
    pinPad({ title: t('APPS_CONFIRM_PIN'), onPin: async (second) => {
      if (second !== first) { closeSheet(); toast(t('APPS_PIN_MISMATCH')); return; }
      const r = await api('/api/apps/pin', { pin: first, token: APPS_TOKEN });
      APPS_TOKEN = r.token; closeSheet(); toast(t('APPS_PIN_SAVED')); after?.();
    } });
  } });
}

// ---- My Apps page
let appsTyped = '', appsTypedTimer = null;
document.addEventListener('keydown', (event) => {
  // On My Apps, typing the 4 digits with the remote's number keys (or a keyboard) also shows the hidden apps.
  if (location.hash !== '#/apps' || !actionSheet.hidden || !/^\d$/.test(event.key) || !document.body.dataset.appsPin) return;
  if (event.target.closest?.('input,textarea,select')) return;
  appsTyped += event.key;
  clearTimeout(appsTypedTimer); appsTypedTimer = setTimeout(() => { appsTyped = ''; }, 4000);
  if (appsTyped.length < 4) return;
  const pin = appsTyped; appsTyped = '';
  api('/api/apps/unlock', { pin }).then(({ token }) => { APPS_TOKEN = token; render(); }).catch((e) => toast(e.message));
});

function confirmDeviceAction(kind) {
  const restart = kind === 'restart';
  sheet(`<h3>${esc(t(restart ? 'APPS_RESTART_CONFIRM' : 'APPS_REBOOT_CONFIRM'))}</h3>
    <p class="muted small" style="padding:0 20px">${esc(t(restart ? 'APPS_RESTART_CONFIRM_DESC' : 'APPS_REBOOT_CONFIRM_DESC'))}</p>
    <button class="opt" id="device-confirm">${restart ? ICON.restart : ICON.power}<span>${esc(t(restart ? 'APPS_RESTART' : 'APPS_REBOOT'))}</span></button>
    <button class="opt" id="device-cancel">${ICON.x}<span>${esc(t('APPS_PIN_CANCEL'))}</span></button>`);
  $('#device-cancel').onclick = closeSheet;
  $('#device-confirm').onclick = async () => {
    try {
      await api(restart ? '/api/apps/restart' : '/api/apps/reboot', {});
      closeSheet();
      toast(t(restart ? 'APPS_RESTARTING' : 'APPS_REBOOTING'));
    } catch (e) {
      if (restart) { toast(e.message); return; }
      closeSheet();
      sheet(`<h3>${esc(t('APPS_REBOOT'))}</h3><p class="muted small" style="padding:0 20px">${esc(e.message)}</p>
        <button class="opt" id="device-accessibility">${ICON.settings}<span>${esc(t('APPS_OPEN_ACCESSIBILITY'))}</span></button>
        <button class="opt" id="device-cancel">${ICON.x}<span>${esc(t('APPS_PIN_CANCEL'))}</span></button>`);
      $('#device-accessibility').onclick = async () => { closeSheet(); try { await api('/api/apps/accessibility', {}); } catch (err) { toast(err.message); } };
      $('#device-cancel').onclick = closeSheet;
      $('#device-accessibility').focus({ preventScroll: true });
    }
  };
  $('#device-confirm').focus({ preventScroll: true });
}

route(/^\/apps$/, async () => {
  window.titleSource = 'apps';
  $('#app').innerHTML = `${pageHeader(t('APPS_TITLE'), { brand: true })}<div class="page"><div id="apps-grid"><p class="muted">${esc(t('LOADING'))}</p></div></div>`;
  // 6.18: Recent apps and All apps are optional sections on My Apps (Settings › My Apps).
  const showRecent = LIB.settings.myAppsShowRecent !== false;
  const showAll = LIB.settings.myAppsShowAll !== false;
  let res, installed = [];
  try {
    const [appRes, installedRes] = await Promise.all([
      api(`/api/apps${appsQuery()}`),
      showAll ? api(`/api/apps/installed${appsQuery()}`).catch(() => ({ apps: [] })) : Promise.resolve({ apps: [] }),
    ]);
    res = appRes; installed = installedRes.apps || [];
  } catch (e) {
    if ($('#apps-grid')) $('#apps-grid').innerHTML = `<p class="muted">${esc(e.message)}</p>`;
    return;
  }
  if (APPS_TOKEN && !res.unlocked) APPS_TOKEN = null;   // the unlock ran out
  if (location.hash !== '#/apps' || !$('#apps-grid')) return;
  const apps = res.apps || [];
  const recent = res.recent || [];
  if (res.hasPin) document.body.dataset.appsPin = '1'; else delete document.body.dataset.appsPin;
  const pinButton = !res.hasPin ? '' : APPS_TOKEN
    ? `<button class="header-action" id="apps-lock" aria-label="${esc(t('APPS_LOCK'))}" title="${esc(t('APPS_LOCK'))}">${ICON.unlock}<span>${esc(t('APPS_LOCK'))}</span></button>`
    : `<button class="header-action icon-only" id="apps-unlock" aria-label="${esc(t('APPS_ENTER_PIN'))}" title="${esc(t('APPS_ENTER_PIN'))}">${ICON.lock}</button>`;
  const manage = `<button class="header-action" id="apps-manage" aria-label="${esc(t('APPS_MANAGE'))}" title="${esc(t('APPS_MANAGE'))}">${ICON.settings}<span>${esc(t('APPS_MANAGE'))}</span></button>`;
  $('#app').innerHTML = `${pageHeader(t('APPS_TITLE'), { brand: true, action: pinButton + manage })}<div class="page"><div id="apps-grid"></div></div>`;
  $('#apps-manage').onclick = manageApps;
  if ($('#apps-unlock')) $('#apps-unlock').onclick = () => unlockApps(render);
  if ($('#apps-lock')) $('#apps-lock').onclick = () => { lockApps(); render(); };
  const grid = $('#apps-grid');
  const systemTiles = [
    { id: 'reboot', title: t('APPS_REBOOT'), desc: t('APPS_REBOOT_DESC'), icon: ICON.power },
    { id: 'restart', title: t('APPS_RESTART'), desc: t('APPS_RESTART_DESC'), icon: ICON.restart },
    { id: 'playstore', title: t('APPS_PLAY_STORE'), desc: t('APPS_PLAY_STORE_DESC'), icon: ICON.playStore },
  ];
  const systemHtml = systemTiles.map((s) => `<button class="app-tile system-tile" data-action="${s.id}" aria-label="${esc(`${s.title}: ${s.desc}`)}">
      <span class="app-icon system-icon">${s.icon}</span><span class="app-name">${esc(s.title)}</span><small>${esc(s.desc)}</small></button>`).join('');
  const userHtml = apps.map((a) => `<button class="app-tile${a.installed ? '' : ' missing'}${a.hidden ? ' hidden-app' : ''}" data-pkg="${esc(a.pkg)}"
      aria-label="${esc(a.installed ? `${t('APPS_OPEN')} ${a.label}` : `${a.label}: ${t('APPS_NOT_INSTALLED')}`)}">
      ${a.hidden ? `<span class="hidden-badge" title="${esc(t('APPS_HIDDEN'))}">${ICON.eyeOff}</span>` : ''}
      ${a.installed ? appIconHtml(a.pkg) : `<span class="app-icon">${ICON.err}</span>`}<span class="app-name">${esc(a.label)}</span>
      ${a.installed ? '' : `<small>${esc(t('APPS_NOT_INSTALLED'))}</small>`}</button>`).join('');
  const launchTile = (a) => `<button class="app-tile" data-launch-pkg="${esc(a.pkg)}" aria-label="${esc(`${t('APPS_OPEN')} ${a.label}`)}">
      ${appIconHtml(a.pkg)}<span class="app-name">${esc(a.label)}</span></button>`;
  const allApps = installed.filter((a) => !a.added);
  const recentHtml = showRecent && recent.length ? `<section class="apps-section" id="apps-recent"><h2 class="section-title">${esc(t('APPS_RECENT_TITLE'))}</h2>
      <div class="app-grid">${recent.map(launchTile).join('')}</div></section>` : '';
  const allHtml = showAll && allApps.length ? `<section class="apps-section" id="apps-all"><h2 class="section-title">${esc(t('APPS_ALL_TITLE'))}</h2>
      <div class="app-grid">${allApps.map(launchTile).join('')}</div></section>` : '';
  grid.innerHTML = `<section class="apps-section" id="apps-mine"><div class="app-grid">${systemHtml}${userHtml}</div></section>` + (apps.length ? ''
    : `<div class="empty apps-empty"><p class="muted">${esc(t('APPS_EMPTY'))}</p>
      <button class="btn blue apps-add" id="apps-add">${ICON.plus}<span>${esc(t('APPS_ADD'))}</span></button></div>`) + recentHtml + allHtml;
  if ($('#apps-add')) $('#apps-add').onclick = manageApps;
  grid.querySelectorAll('[data-action]').forEach((tile) => {
    tile.onclick = async () => {
      if (!APP) { toast(t('APPS_ONLY_IN_APP')); return; }
      if (tile.dataset.action === 'playstore') {
        try { await api('/api/apps/play-store', {}); } catch (e) { toast(e.message); }
        return;
      }
      confirmDeviceAction(tile.dataset.action);
    };
  });
  grid.querySelectorAll('.app-tile[data-pkg]').forEach((tile) => {
    tile.onclick = async () => {
      if (!APP) { toast(t('APPS_ONLY_IN_APP')); return; }
      if (tile.classList.contains('missing')) { manageApps(); return; }
      try { await api('/api/apps/open', { pkg: tile.dataset.pkg, token: APPS_TOKEN }); } catch (e) { toast(e.message); }
    };
  });
  grid.querySelectorAll('[data-launch-pkg]').forEach((tile) => {
    tile.onclick = async () => {
      if (!APP) { toast(t('APPS_ONLY_IN_APP')); return; }
      try { await api('/api/apps/launch', { pkg: tile.dataset.launchPkg, token: APPS_TOKEN }); } catch (e) { toast(e.message); }
    };
  });
});

/** Settings › My Apps: the user's apps (reorder / hide / remove), the PIN, and every app on the device (add / remove). */
let appsFilter = '';
async function drawAppsSettings(focusKey) {
  const box = $('#apps-settings');
  if (!box) return;
  let res, installed;
  try {
    [res, { apps: installed }] = await Promise.all([api(`/api/apps${appsQuery()}`), api(`/api/apps/installed${appsQuery()}`)]);
  } catch (e) { box.innerHTML = `<p class="muted">${esc(e.message)}</p>`; return; }
  if (!box.isConnected) return;
  if (APPS_TOKEN && !res.unlocked) APPS_TOKEN = null;
  const mine = res.apps;
  const unlocked = !!APPS_TOKEN;
  const order = mine.map((a) => a.pkg);
  const hiddenSet = new Set(mine.filter((a) => a.hidden).map((a) => a.pkg));
  const button = (key, attr, pkg, icon, label, disabled, pressed) =>
    `<button class="icon-btn${pressed ? ' on' : ''}" data-k="${key}:${esc(pkg)}" ${attr}="${esc(pkg)}" aria-label="${esc(label)}" title="${esc(label)}"${pressed !== undefined ? ` aria-pressed="${pressed}"` : ''}${disabled ? ' disabled' : ''}>${icon}</button>`;
  const added = mine.length ? mine.map((a, i) => `<div class="r app-row">${a.installed ? appIconHtml(a.pkg, 'small') : `<span class="app-icon small">${ICON.err}</span>`}
      <span class="grow"><b>${esc(a.label)}</b>${a.hidden ? `<small>${esc(t('APPS_HIDDEN'))}</small>` : a.installed ? '' : `<small>${esc(t('APPS_NOT_INSTALLED'))}</small>`}</span>
      ${unlocked ? button('hide', 'data-hide', a.pkg, ICON.eyeOff, `${t(a.hidden ? 'APPS_UNHIDE' : 'APPS_HIDE')}: ${a.label}`, false, a.hidden) : ''}
      ${button('up', 'data-up', a.pkg, ICON.up, `${t('APPS_MOVE_UP')}: ${a.label}`, i === 0)}
      ${button('down', 'data-down', a.pkg, ICON.downArrow, `${t('APPS_MOVE_DOWN')}: ${a.label}`, i === mine.length - 1)}
      ${button('rm', 'data-remove', a.pkg, ICON.x, `${t('APPS_REMOVE')}: ${a.label}`, false)}</div>`).join('')
    : `<div class="r"><span class="grow muted">${esc(t('APPS_NONE_ADDED'))}</span></div>`;
  const action = (id, title, desc, icon) => `<button class="r setting-action" id="${id}" data-k="${id}"><span class="grow"><b>${esc(title)}</b>${desc ? `<small>${esc(desc)}</small>` : ''}</span>${icon}</button>`;
  const pinRows = !res.hasPin ? [action('pin-set', t('APPS_SET_PIN'), t('APPS_SET_PIN_DESC'), ICON.lock)]
    : unlocked ? [action('pin-lock', t('APPS_LOCK'), t('APPS_LOCK_DESC'), ICON.unlock), action('pin-change', t('APPS_CHANGE_PIN'), '', ICON.chev), action('pin-remove', t('APPS_REMOVE_PIN'), t('APPS_REMOVE_PIN_DESC'), ICON.chev)]
    : [action('pin-unlock', t('APPS_SHOW_HIDDEN'), t('APPS_SHOW_HIDDEN_DESC'), ICON.lock)];
  const device = installed.map((a) => `<button class="r setting-action app-row" data-k="tog:${esc(a.pkg)}" data-toggle="${esc(a.pkg)}" data-name="${esc(`${a.label} ${a.pkg}`.toLowerCase())}" aria-pressed="${a.added}">
      ${appIconHtml(a.pkg, 'small')}<span class="grow"><b>${esc(a.label)}</b><small>${esc(a.hidden ? `${a.pkg} · ${t('APPS_HIDDEN')}` : a.pkg)}</small></span><span class="switch ${a.added ? 'on' : ''}"></span></button>`).join('');
  box.innerHTML = `<section class="settings-section"><h2 class="section-title">${esc(t('APPS_ADDED_SECTION'))}</h2><p class="muted small">${esc(t('APPS_ADDED_DESC'))}</p><div class="set">${added}</div>
      <a class="btn grey apps-open-page" href="#/apps">${ICON.apps}<span>${esc(t('APPS_TITLE'))}</span></a>
      <h2 class="section-title apps-pin-title">${esc(t('APPS_HIDDEN_SECTION'))}</h2><div class="set">${pinRows.join('')}</div></section>
    <section class="settings-section"><h2 class="section-title">${esc(t('APPS_DEVICE'))}</h2><p class="muted small">${esc(t('APPS_DEVICE_DESC'))}</p><div class="set">
      <label class="r setting-select"><span class="grow"><b>${esc(t('APPS_FILTER'))}</b></span><input id="apps-filter" type="search" autocomplete="off" aria-label="${esc(t('APPS_FILTER'))}" value="${esc(appsFilter)}"></label>
      ${device}<div class="r" id="apps-no-match" hidden><span class="grow muted">${esc(t('APPS_NO_MATCH'))}</span></div></div></section>`;
  const filter = () => {
    const q = appsFilter.trim().toLowerCase();
    let shown = 0;
    box.querySelectorAll('[data-toggle]').forEach((row) => { row.hidden = !!q && !row.dataset.name.includes(q); if (!row.hidden) shown++; });
    $('#apps-no-match').hidden = shown > 0;
  };
  filter();
  $('#apps-filter').oninput = (e) => { appsFilter = e.target.value; filter(); };
  const label = (pkg) => (installed.find((a) => a.pkg === pkg) || mine.find((a) => a.pkg === pkg))?.label || pkg;
  const save = async (next, hidden, key, message) => {
    box.querySelectorAll('button').forEach((b) => { b.disabled = true; });
    try {
      await api('/api/apps/save', { apps: next, hidden: [...hidden].filter((p) => next.includes(p)), token: APPS_TOKEN });
      if (message) toast(message);
    } catch (e) { toast(e.message); }
    await drawAppsSettings(key);
  };
  box.querySelectorAll('[data-toggle]').forEach((b) => {
    b.onclick = () => {
      const pkg = b.dataset.toggle;
      if (order.includes(pkg)) save(order.filter((p) => p !== pkg), hiddenSet, b.dataset.k, t('APPS_REMOVED_TOAST', { name: label(pkg) }));
      else save([...order, pkg], hiddenSet, b.dataset.k, t('APPS_ADDED_TOAST', { name: label(pkg) }));
    };
  });
  box.querySelectorAll('[data-remove]').forEach((b) => {
    b.onclick = () => { const pkg = b.dataset.remove; save(order.filter((p) => p !== pkg), hiddenSet, `tog:${pkg}`, t('APPS_REMOVED_TOAST', { name: label(pkg) })); };
  });
  box.querySelectorAll('[data-hide]').forEach((b) => {
    b.onclick = () => {
      const pkg = b.dataset.hide; const next = new Set(hiddenSet);
      if (next.has(pkg)) next.delete(pkg); else next.add(pkg);
      save(order, next, b.dataset.k, t(next.has(pkg) ? 'APPS_HIDDEN_TOAST' : 'APPS_UNHIDDEN_TOAST', { name: label(pkg) }));
    };
  });
  const move = (pkg, delta, key) => {
    const next = [...order]; const i = next.indexOf(pkg); const j = i + delta;
    if (i < 0 || j < 0 || j >= next.length) return;
    [next[i], next[j]] = [next[j], next[i]];
    save(next, hiddenSet, (j === 0 && delta < 0) || (j === next.length - 1 && delta > 0) ? `${delta < 0 ? 'down' : 'up'}:${pkg}` : key);
  };
  box.querySelectorAll('[data-up]').forEach((b) => { b.onclick = () => move(b.dataset.up, -1, b.dataset.k); });
  box.querySelectorAll('[data-down]').forEach((b) => { b.onclick = () => move(b.dataset.down, 1, b.dataset.k); });
  const redraw = (key) => () => drawAppsSettings(key);
  if ($('#pin-set')) $('#pin-set').onclick = () => choosePin(redraw('pin-lock'));
  if ($('#pin-unlock')) $('#pin-unlock').onclick = () => unlockApps(redraw('pin-lock'));
  if ($('#pin-lock')) $('#pin-lock').onclick = () => { lockApps(); drawAppsSettings('pin-unlock'); };
  if ($('#pin-change')) $('#pin-change').onclick = () => choosePin(redraw('pin-change'));
  if ($('#pin-remove')) $('#pin-remove').onclick = async () => {
    try { await api('/api/apps/pin', { pin: null, token: APPS_TOKEN }); APPS_TOKEN = null; toast(t('APPS_PIN_REMOVED')); } catch (e) { toast(e.message); }
    drawAppsSettings('pin-set');
  };
  if (focusKey) {
    const target = [...box.querySelectorAll('[data-k]')].find((el) => el.dataset.k === focusKey && !el.disabled && !el.hidden);
    target?.focus({ preventScroll: true }); target?.scrollIntoView({ block: 'nearest' });
  }
}

// ---------------------------------------------------------------- 6.14 Remap Xiaomi Remote Buttons
const REMOTE_BUTTON_KEYS = { netflix: 'REMOTE_BUTTON_NETFLIX', prime: 'REMOTE_BUTTON_PRIME', youtube: 'REMOTE_BUTTON_YOUTUBE', apps: 'REMOTE_BUTTON_APPS', back: 'REMOTE_BUTTON_BACK', home: 'REMOTE_BUTTON_HOME' };
let remoteRepairTimer = null;
function scheduleRemoteRepairRefresh() {
  clearTimeout(remoteRepairTimer);
  remoteRepairTimer = setTimeout(async () => {
    if (location.hash !== '#/remote-buttons' || !$('#remote-page')) return;
    let st = null;
    try { st = await api(`/api/remote/status${appsQuery()}`); } catch (e) {}
    if (st && st.repair && st.repair.running) { await drawRemoteButtons('remote-adb-repair'); return; }
    await drawRemoteButtons('remote-adb-repair');
  }, 1000);
}

/** Settings › Remap Xiaomi Remote Buttons: map each Xiaomi remote app button to an installed app, Do nothing or Default. */
async function drawRemoteButtons(focusKey) {
  const box = $('#remote-page');
  if (!box) return;
  let status;
  try {
    status = await api(`/api/remote/status${appsQuery()}`);
  } catch (e) {
    box.innerHTML = `<p class="muted">${esc(e.message)}</p><button class="btn grey" id="remote-refresh">${esc(t('REMOTE_CHECK_AGAIN'))}</button>`;
    if ($('#remote-refresh')) $('#remote-refresh').onclick = () => drawRemoteButtons('remote-refresh');
    return;
  }
  if (!box.isConnected) return;
  const apps = status.apps || [];
  const missing = Array.isArray(status.missing) ? status.missing : [];
  const service = status.service || 'off';
  const enabled = status.enabled !== false;   // the user's Remote button service switch
  const repair = status.repair || null;
  const repairRunning = !!(repair && repair.running);
  let statusClass, statusTitle, statusDetail;
  if (!enabled) {
    statusClass = 'disabled';
    statusTitle = t('REMOTE_DISABLED_TITLE');
    statusDetail = t('REMOTE_DISABLED_DETAIL');
  } else if (service === 'on') {
    statusClass = 'on';
    statusTitle = t('REMOTE_STATUS_ON');
    statusDetail = t('REMOTE_STATUS_ON_DETAIL');
  } else if (service === 'starting') {
    statusClass = 'starting';
    statusTitle = t('REMOTE_STATUS_STARTING');
    statusDetail = t('REMOTE_STATUS_STARTING_DETAIL');
  } else {
    statusClass = 'off';
    statusTitle = t('REMOTE_STATUS_OFF');
    statusDetail = t('REMOTE_STATUS_OFF_DETAIL');
  }
  const actions = [];
  if (enabled) {
    actions.push(`<button class="btn grey" id="remote-adb-repair"${repairRunning ? ' disabled' : ''}>${ICON.settings}<span>${esc(t(repairRunning ? 'REMOTE_ADB_REPAIR_RUNNING' : 'REMOTE_ADB_REPAIR'))}</span></button>`);
    if (repair && repair.message) actions.push(`<p class="${repair.ok === false && !repairRunning ? 'remote-warning' : 'muted small'}">${esc(repair.message)}</p>`);
  }
  if (enabled && service !== 'on') {
    actions.push(`<button class="btn grey" id="remote-accessibility">${ICON.settings}<span>${esc(t('REMOTE_OPEN_SETTINGS'))}</span></button>`);
    actions.push(`<button class="btn grey" id="remote-refresh"><span>${esc(t('REMOTE_CHECK_AGAIN'))}</span></button>`);
    if (!status.restrictedAllowed) actions.push(`<p class="muted small">${esc(t('REMOTE_RESTRICTED_HINT'))}</p>`);
  }
  if (enabled && !status.canRestore) actions.push(`<p class="muted small">${esc(t('REMOTE_RESTORE_HINT'))}</p>`);
  if (enabled && missing.length) actions.push(`<p class="remote-warning">${esc(t('REMOTE_MISSING_MANY'))}</p>`);
  const rows = (status.buttons || []).map((b) => {
    const value = b.value || 'default';
    const app = apps.find((a) => a.pkg === value);
    const known = value === 'default' || value === 'none' || !!app;
    const appOptions = apps.map((a) => `<option value="${esc(a.pkg)}"${a.pkg === value ? ' selected' : ''}>${esc(a.label)}</option>`).join('');
    const missingOption = known ? '' : `<option value="${esc(value)}" selected>${esc(t('REMOTE_MISSING_APP', { pkg: value }))}</option>`;
    const hint = value === 'default' ? t('REMOTE_DEFAULT_DESC') : value === 'none' ? t('REMOTE_NONE_DESC')
      : (missing.includes(b.id) || !app) ? t('REMOTE_MISSING_DESC') : t('REMOTE_OPEN_DESC', { app: app.label });
    const title = t(REMOTE_BUTTON_KEYS[b.id] || b.id);
    return `<label class="r setting-select remote-key-row">
      <span class="grow"><b>${esc(title)}</b><small>${esc(hint)}</small></span>
      <select data-remote="${esc(b.id)}" aria-label="${esc(title)}">
        <option value="default"${value === 'default' ? ' selected' : ''}>${esc(t('REMOTE_DEFAULT'))}</option>
        <option value="none"${value === 'none' ? ' selected' : ''}>${esc(t('REMOTE_NOTHING'))}</option>
        <optgroup label="${esc(t('REMOTE_APPS'))}">${appOptions}${missingOption}</optgroup>
      </select></label>`;
  }).join('');
  box.innerHTML = `<section class="settings-section"><h2 class="section-title">${esc(t('REMOTE_STATUS_SECTION'))}</h2>
      <div class="set">
        <button class="r setting-action" id="remote-service-toggle" aria-pressed="${enabled}">
          <span class="grow"><b>${esc(t('REMOTE_SERVICE_TOGGLE'))}</b><small>${esc(t('REMOTE_SERVICE_TOGGLE_DESC'))}</small></span>
          <span class="switch ${enabled ? 'on' : ''}"></span>
        </button>
        <div class="r remote-status ${esc(statusClass)}" role="status"><span class="remote-dot" aria-hidden="true"></span><span class="grow"><b>${esc(statusTitle)}</b><small>${esc(statusDetail)}</small></span></div>
      </div>
      ${actions.length ? `<div class="remote-status-actions">${actions.join('')}</div>` : ''}</section>
    <section class="settings-section"><h2 class="section-title">${esc(t('REMOTE_SECTION'))}</h2><p class="muted small">${esc(t('REMOTE_SECTION_DESC'))}</p><div class="set" id="remote-rows">${rows}</div></section>`;
  const toggle = $('#remote-service-toggle');
  if (toggle) toggle.onclick = async () => {
    toggle.disabled = true;
    const want = !enabled;
    try {
      const saved = await api('/api/remote/service', { enabled: want, token: APPS_TOKEN });
      await drawRemoteButtons('remote-service-toggle');
      // After disableSelf() Android needs the service enabled again. With WRITE_SECURE_SETTINGS granted Player puts it
      // back by itself (refresh once it has done so); otherwise open Accessibility settings for the user.
      if (want && saved && saved.service === 'off' && (!saved.canRestore || !saved.restrictedAllowed)) {
        try { await api('/api/apps/accessibility', {}); } catch (e) { toast(e.message); }
      } else if (want && saved && saved.canRestore && saved.restrictedAllowed && saved.service !== 'on') {
        setTimeout(() => { if (location.hash === '#/remote-buttons') drawRemoteButtons('remote-service-toggle'); }, 2500);
      }
    } catch (e) {
      toast(e.message);
      await drawRemoteButtons('remote-service-toggle');
    }
  };
  const repairBtn = $('#remote-adb-repair');
  if (repairBtn) repairBtn.onclick = async () => {
    repairBtn.disabled = true;
    try {
      await api('/api/remote/repair', { token: APPS_TOKEN });
      await drawRemoteButtons('remote-adb-repair');
    } catch (e) {
      toast(e.message);
      await drawRemoteButtons('remote-adb-repair');
    }
  };
  if (repairRunning) scheduleRemoteRepairRefresh();
  const accessibility = $('#remote-accessibility');
  if (accessibility) accessibility.onclick = async () => { try { await api('/api/apps/accessibility', {}); } catch (e) { toast(e.message); } };
  const refresh = $('#remote-refresh');
  if (refresh) refresh.onclick = () => drawRemoteButtons('remote-refresh');
  box.querySelectorAll('select[data-remote]').forEach((select) => {
    select.onchange = async () => {
      const next = {};
      box.querySelectorAll('select[data-remote]').forEach((el) => { next[el.dataset.remote] = el.value; });
      select.disabled = true;
      try {
        const saved = await api('/api/config', { remoteKeys: next });
        if (LIB && LIB.settings) LIB.settings.remoteKeys = saved.remoteKeys;
        toast(t('TOAST_SAVED'));
      } catch (e) {
        toast(e.message);
      }
      await drawRemoteButtons(select.dataset.remote);
    };
  });
  if (focusKey) {
    const target = focusKey === 'remote-service-toggle' ? $('#remote-service-toggle')
      : focusKey === 'remote-adb-repair' ? $('#remote-adb-repair')
      : focusKey === 'remote-refresh' ? $('#remote-refresh')
      : box.querySelector(`select[data-remote="${focusKey}"]`);
    target?.focus({ preventScroll: true }); target?.scrollIntoView({ block: 'nearest' });
  }
}

route(/^\/remote-buttons$/, async () => {
  window.titleSource = 'remote';
  await loadLibrary();
  if (location.hash !== '#/remote-buttons') return;
  $('#app').innerHTML = `${pageHeader(t('REMOTE_TITLE'), { back: '#/settings' })}<div class="page settings-page"><div class="settings-grid"><div id="remote-page"><p class="muted">${esc(t('LOADING'))}</p></div></div></div>`;
  await drawRemoteButtons();
});

// ---------------------------------------------------------------- Settings
route(/^\/settings$/, async () => {
  await loadLibrary();
  if (location.hash === '#/settings') drawSettings();
});

function audioLanguageField(settings, inSettings = false) {
  const options = Object.entries(settings.audioOptions);
  const primary = settings.audioLanguage || 'eng';
  const order = settings.audioOrder.map(code => settings.audioOptions[code] || code).join(' → ');
  const hint = esc(t('AUDIO_ORDER', { order }));
  if (inSettings) return `<label class="r audio-setting setting-select">
    <span class="grow"><b>${t('AUDIO_LANGUAGE')}</b><small>${hint}</small></span>
    <select id="audio-language" aria-label="${esc(t('AUDIO_LANGUAGE'))}">${options.map(([key, label]) =>
      `<option value="${esc(key)}"${key === primary ? ' selected' : ''}>${esc(label)}</option>`).join('')}</select>
    </label>`;
  return `<div class="audio-setting filter-bar">
    ${filterSelect('audio-language', t('AUDIO_LANGUAGE'), options, primary)}
    <p class="muted small">${hint}</p>
  </div>`;
}

function bindAudioLanguage(settings) {
  const select = $('#audio-language');
  if (!select) return;
  select.onchange = async () => {
    select.disabled = true;
    try {
      const updated = await api('/api/config', { audioLanguage: select.value });
      settings.audioLanguage = updated.audioLanguage;
      const panel = select.closest('.audio-setting');
      if (!panel.isConnected) return;
      panel.outerHTML = audioLanguageField(updated, panel.classList.contains("setting-select"));
      bindAudioLanguage(settings);
      $('#audio-language')?.focus();
      toast('Audio language saved');
    } catch (error) {
      select.value = settings.audioLanguage || 'eng';
      toast(error.message);
    } finally {
      select.disabled = false;
    }
  };
}

let settingsTab = 'general';

/** "Translate from": the translation source languages in order, each movable and removable. */
function sourceRows(s) {
  const names = s.translationLanguages || {};
  const sources = (s.subtitleSources || []).filter(code => code !== (s.translationLanguage || s.subtitleLanguage || 'eng'));
  if (!sources.length) return ['<div class="r"><span class="grow"><b>No preferred languages</b><small>Any available language is used, best match first.</small></span></div>'];
  const ordinal = ['Tried first', 'Tried second', 'Tried third'];  // other languages still follow after these
  return sources.map((code, i) => `<div class="r source-row"><span class="grow"><b>${i + 1}. <span>${esc(names[code] || code)}</span></b><small>${ordinal[i] || `Tried ${i + 1}th`}</small></span>
    <span class="row-actions"><button class="chip-move" data-source-move="${code}" data-dir="-1" aria-label="Move ${esc(names[code] || code)} up"${i === 0 ? ' disabled' : ''}>↑</button><button class="chip-move" data-source-move="${code}" data-dir="1" aria-label="Move ${esc(names[code] || code)} down"${i === sources.length - 1 ? ' disabled' : ''}>↓</button><button class="chip-move" data-source-remove="${code}" aria-label="Remove ${esc(names[code] || code)}">✕</button></span></div>`);
}

/** Settings: General · Player · Streaming · Downloads · Integrations · About. */
function drawSettings() {
  const restore = navigation.remember($('#app'));
  const s = LIB.settings;
  const sw = (k, title, desc, defaultOn) => {
    const on = defaultOn ? s[k] !== false : !!s[k];
    return `<button class="r setting-action" data-t="${k}" aria-pressed="${on}"><span class="grow"><b>${title}</b>${desc ? `<small>${desc}</small>` : ''}</span><span class="switch ${on ? 'on' : ''}"></span></button>`;
  };
  const sel = (k, title, desc, options, value, numeric = false) => `<label class="r setting-select"><span class="grow"><b>${title}</b>${desc ? `<small>${desc}</small>` : ''}</span>
    <select data-cfg="${k}"${numeric ? ' data-num="1"' : ''} aria-label="${esc(title)}">${options.map(([v, label]) => `<option value="${esc(String(v))}"${String(v) === String(value) ? ' selected' : ''}>${esc(label)}</option>`).join('')}</select></label>`;
  const link = (href, title, desc) => `<a class="r" href="${href}"><span class="grow"><b>${title}</b>${desc ? `<small>${desc}</small>` : ''}</span>${ICON.chev}</a>`;
  const group = (title, rows) => `<section class="settings-section"><h2 class="section-title">${title}</h2><div class="set">${rows.join('')}</div></section>`;
  const secs = (n) => n === 1 ? t('SECOND') : t('SECONDS', { n });
  const tabs = [['general', 'SETTINGS_NAV_GENERAL'], ['remote', 'SETTINGS_NAV_REMOTE'], ['player', 'SETTINGS_NAV_PLAYER'], ['subtitles', 'SETTINGS_SECTION_SUBTITLES'], ['streaming', 'SETTINGS_NAV_STREAMING'], ['rules', 'RULES_NAV'], ['downloads', 'SETTINGS_NAV_OFFLINE'], ['integrations', 'SETTINGS_NAV_INTEGRATIONS'], ['apps', 'SETTINGS_NAV_APPS'], ['about', 'SETTINGS_ABOUT']];
  const subPreview = () => {
    const bg = { none: 'transparent', semi: 'rgba(0,0,0,.6)', solid: '#000' }[s.subBackground || 'semi'];
    const edge = { none: 'none', shadow: '2px 2px 3px #000', outline: '-2px -2px 0 #000, 2px -2px 0 #000, -2px 2px 0 #000, 2px 2px 0 #000' }[s.subOutline || 'shadow'];
    const size = [0.85, 1.15, 1.4, 1.7, 2][s.subSize ?? 1];
    return `<div class="r sub-preview-row"><span class="grow"><b>${t('SETTINGS_SUBTITLES_PREVIEW')}</b><small>${t('SETTINGS_SUBTITLES_ALL_PLAYERS')}</small></span></div>
      <div class="sub-preview" aria-hidden="true"><span style="color:${esc(s.subColor || '#FFFFFF')};background:${bg};text-shadow:${edge};font-size:${(1.1 * size).toFixed(2)}rem">${esc(t('SETTINGS_SUBTITLES_PREVIEW_TEXT'))}</span></div>`;
  };
  const q = [['auto', 'Best for this device', s.deviceCaps ? `Recommended · ${s.deviceCaps}` : 'Recommended · picks the resolution that fills your screen'], ['720p', 'Standard', 'Downloads faster, uses less storage'], ['1080p', 'Higher', 'Full HD, uses more storage'], ['2160p', 'Best', '4K when available, very large files']];
  let body = '';
  if (settingsTab === 'general') body = [
    `<section class="settings-section" id="home-screen-section"><h2 class="section-title">${esc(t('HOME_SCREEN_SECTION'))}</h2><div class="set" id="home-screen-set"><button class="r setting-action" id="home-screen-action"><span class="grow"><b>${esc(t('LOADING'))}</b></span>${ICON.chev}</button></div></section>`,
    group(t('HOME_SCREEN_BEHAVIOUR'), [
      sw('homeReturnHome', t('HOME_RETURN_HOME'), t('HOME_RETURN_HOME_DESC'), true),
      sw('homeBackStays', t('HOME_BACK_STAYS'), t('HOME_BACK_STAYS_DESC'), true),
    ]),
    `<section class="settings-section" id="wifi-lock-section"><h2 class="section-title">${esc(t('WIFI_LOCK_SECTION'))}</h2><div class="set" id="wifi-lock-set"><div class="r"><span class="grow muted">${esc(t('LOADING'))}</span></div></div></section>`,
    `<section class="settings-section" id="remote-setup"><h2 class="section-title">${APP ? 'Set up from phone or computer' : 'Phone & computer setup'}</h2><div class="set"><div class="r"><span class="grow"><small>Loading…</small></span></div></div></section>`,
    group(t('SETTINGS_GROUP_LANGUAGE_DISPLAY'), [
      sel('uiLanguage', t('SETTINGS_INTERFACE_LANGUAGE'), '', Object.entries(UI_LANGUAGE_NAMES), s.uiLanguage || 'en'),
      sel('uiZoom', t('SETTINGS_UI_ZOOM'), t('SETTINGS_UI_ZOOM_DESC'), [[60, '60%'], [70, '70%'], [80, '80%'], [90, '90%'], [100, '100%'], [115, '115%'], [130, '130%']], s.uiZoom || 100, true),
      `<div class="r"><span class="grow"><b>Theme</b><small>Dark suits a TV in a dim room. Applies to this device.</small></span><span class="theme-picker" role="group" aria-label="Theme">${[['dark', 'Dark'], ['light', 'Light'], ['system', 'System']].map(([k, label]) => `<button data-theme-choice="${k}" aria-pressed="${(localStorage.getItem(THEME_KEY) || 'dark') === k}">${label}</button>`).join('')}</span></div>`,
      `<div class="r glass-setting"><span class="grow"><b>${esc(t('GLASS_TRANSPARENCY'))}</b><small>${esc(t('GLASS_TRANSPARENCY_DESC'))}</small></span><span class="glass-range"><input id="glass-transparency" type="range" min="0" max="100" step="5" value="${s.glassTransparency ?? GLASS_TRANSPARENCY_DEFAULT}" aria-label="${esc(t('GLASS_TRANSPARENCY'))}"><output id="glass-transparency-value">${s.glassTransparency ?? GLASS_TRANSPARENCY_DEFAULT}%</output></span></div>`,
      `<div class="r glass-setting glass-color-row"><span class="grow"><b>${esc(t('GLASS_COLOR'))}</b><small>${esc(t('GLASS_COLOR_DESC'))}</small></span><span class="glass-colors" role="group" aria-label="${esc(t('GLASS_COLOR'))}">${[['#232646', 'GLASS_VIOLET'], ['#151d3b', 'GLASS_INDIGO'], ['#0c2d3e', 'GLASS_OCEAN'], ['#0e2f28', 'GLASS_EMERALD'], ['#32250f', 'GLASS_AMBER'], ['#331a2c', 'GLASS_ROSE'], ['#1c1e26', 'GLASS_GRAPHITE']].map(([hex, name]) => `<button class="glass-swatch" data-glass-color="${hex}" aria-label="${esc(t(name))}" title="${esc(t(name))}" aria-pressed="${(s.glassColor || GLASS_COLOR_DEFAULT).toUpperCase() === hex}"><i style="--glass-swatch:${hex}"></i></button>`).join('')}<label class="glass-custom" title="${esc(t('GLASS_COLOR_CUSTOM'))}"><input id="glass-color" type="color" value="${esc((s.glassColor || GLASS_COLOR_DEFAULT).toLowerCase())}" aria-label="${esc(t('GLASS_COLOR_CUSTOM'))}"><span>${esc(t('GLASS_COLOR_CUSTOM'))}</span></label></span></div>`,
      sw('showTitles', t('SETTINGS_SHOW_TITLE_UNDER_CATALOG_ITEMS'), '', false),
      sw('blurUnwatched', t('SETTINGS_BLUR_UNWATCHED_IMAGE'), t('SETTINGS_BLUR_DESC'), false),
      sw('navSounds', 'Navigation sounds', 'Soft tone when moving between items, with a different rising chime when opening one.', true),
      sw('launchOnBoot', 'Open AtlasMedia Player at startup', 'Try to open the app after Android finishes starting.', false),
      link('#/remote-buttons', t('REMOTE_TITLE'), t('REMOTE_GENERAL_DESC')),
      link('#/categories', 'Categories', 'Reality, Speed and your own categories for Discover and the Library.'),
      ...(APP ? [`<button class="r setting-action" id="screen-pin"><span class="grow"><b>${window.Android.isScreenPinned() ? 'Unpin AtlasMedia Player' : 'Pin AtlasMedia Player to the screen'}</b><small>Android asks before pinning the app.</small></span>${ICON.chev}</button>`] : []),
      link('#/config-master', 'Config Master', 'Share settings with other AtlasMedia Players on your local network.'),
    ]),
    group(t('SAVER_SECTION'), [
      sw('screenSaver', t('SAVER_ON'), t('SAVER_ON_DESC'), false),
      ...(s.screenSaver ? [
        sel('saverDelay', t('SAVER_DELAY'), t('SAVER_DELAY_DESC'), [2, 5, 10, 15].map((n) => [n, t('SAVER_MINUTES', { n })]), s.saverDelay || 5, true),
        sel('saverContent', t('SAVER_CONTENT'), t('SAVER_CONTENT_DESC'), [['smart', t('SAVER_SMART')], ['library', t('SAVER_LIBRARY')], ['clock', t('SAVER_CLOCK')]], s.saverContent || 'smart'),
        sel('saverDim', t('SAVER_DIM'), t('SAVER_DIM_DESC'), [...[5, 15, 30].map((n) => [n, t('SAVER_MINUTES', { n })]), [60, t('SAVER_HOUR')], [0, t('SAVER_NEVER')]], s.saverDim ?? 15, true),
        sel('saverSleep', t('SAVER_SLEEP'), t('SAVER_SLEEP_DESC'), [...[5, 15, 30].map((n) => [n, t('SAVER_MINUTES', { n })]), [60, t('SAVER_HOUR')], [120, t('SAVER_HOURS', { n: 2 })], [0, t('SAVER_NEVER')]], s.saverSleep ?? 15, true),
      ] : []),
      APP ? `<button class="r setting-action" id="saver-preview"><span class="grow"><b>${t('SAVER_PREVIEW')}</b></span>${ICON.chev}</button>` : '',
    ]),
    group(t('SETTINGS_ACCOUNT'), [link('#/sources', t('SETTINGS_ACCOUNT_SOURCES'), s.signedIn ? `${esc(s.accountEmail)}` : s.hasSources ? 'Stream source configured' : 'Add your AIOStreams link')]),
  ].join('');
  else if (settingsTab === 'subtitles') body = [
    group(t('SETTINGS_SECTION_SUBTITLES'), [
      sel('translationLanguage', 'Subtitle language', 'The language subtitles are shown in. Separate from the interface language.',
        Object.entries(s.translationLanguages || { ell: 'Greek' }), s.translationLanguage || s.subtitleLanguage || 'eng'),
      sw('autoOnlineSubs', t('SETTINGS_SUBTITLES_AUTO_SELECT'), t('SETTINGS_SUBTITLES_AUTO_DESC'), true),
      sel('maxSubsPerLang', 'Subtitles kept per language', 'How many matching subtitles are saved with each download, so you can switch if one is off.', [[1, '1'], [2, '2'], [3, '3'], [4, '4'], [5, '5']], s.maxSubsPerLang ?? 2, true),
    ]),
    group('Preferred source languages', [
      '<p class="r setting-note"><span class="grow"><small>Used only when no subtitle in your subtitle language is found in the video, in your downloads or on OpenSubtitles. These languages only set the order, they never limit it: a subtitle made for this exact release is preferred, then one with the same frame rate, then this order, then any other language.</small></span></p>',
      ...sourceRows(s),
      `<button class="r setting-action" id="source-add"><span class="grow"><b>Add a language</b></span>${ICON.plus}</button>`,
      sw('showSourceFallback', 'Show the source subtitle if there is no translation', 'Your preferred languages first, then any other language. Also shown while the first part is being translated.', true),
    ]),
    group('Subtitle appearance', [
      subPreview(),
      sel('subSize', t('SETTINGS_SUBTITLES_SIZE'), '', [[0, t('SIZE_SMALL')], [1, t('SIZE_MEDIUM')], [2, t('SIZE_LARGE')], [3, t('SIZE_XL')], [4, t('SIZE_XXL')]], s.subSize ?? 1, true),
      sel('subColor', t('SETTINGS_SUBTITLES_COLOR'), '', [['#FFFFFF', t('SETTINGS_SUBTITLES_COLOR_WHITE')], ['#FFFF00', t('SETTINGS_SUBTITLES_COLOR_YELLOW')], ['#00FFFF', t('SETTINGS_SUBTITLES_COLOR_CYAN')], ['#00FF00', t('SETTINGS_SUBTITLES_COLOR_GREEN')], ['#FF00FF', t('SETTINGS_SUBTITLES_COLOR_MAGENTA')]], s.subColor || '#FFFFFF'),
      `<div class="r swatch-row"><span class="grow"><b>Quick colours</b><small>Choose a colour, the preview above changes with it.</small></span><span class="swatches" role="group" aria-label="Subtitle colour">${[['#FFFFFF', 'White'], ['#FFFF00', 'Yellow'], ['#00FFFF', 'Cyan'], ['#00FF00', 'Green'], ['#FF00FF', 'Magenta']].map(([c, n]) => `<button class="swatch" data-swatch="${c}" aria-label="${n}" aria-pressed="${(s.subColor || '#FFFFFF').toUpperCase() === c}" style="--sw:${c}"></button>`).join('')}</span></div>`,
      sel('subBackground', t('SETTINGS_SUBTITLES_BACKGROUND'), '', [['none', t('BG_NONE')], ['semi', t('BG_SEMI')], ['solid', t('BG_SOLID')]], s.subBackground || 'semi'),
      sel('subOutline', t('SETTINGS_SUBTITLES_EDGES'), '', [['none', t('EDGE_NONE')], ['shadow', t('SETTINGS_SUBTITLES_EDGES_SHADOW')], ['outline', t('EDGE_OUTLINE')]], s.subOutline || 'shadow'),
      link('#/ai', t('SETTINGS_AI_SUBS'), t('SETTINGS_AI_SUBS_DESC')),
    ]),
  ].join('');
  else if (settingsTab === 'player') body = [
    group(t('SETTINGS_SECTION_AUDIO'), [audioLanguageField(s, true), sw('passthrough', t('SETTINGS_AUDIO_PASSTHROUGH'), t('SETTINGS_PASSTHROUGH_DESC'), false)]),
    group(t('SETTINGS_SECTION_CONTROLS'), [
      sel('seekSeconds', t('SETTINGS_REWIND_FAST_FORWARD_DURATION'), t('SETTINGS_SEEK_DESC'), [1, 2, 5, 10, 15, 20, 30].map((n) => [n, secs(n)]), s.seekSeconds || 10, true),
      sw('progressiveSeek', t('SETTINGS_PROGRESSIVE_SEEK'), t('SETTINGS_PROGRESSIVE_DESC'), true),
    ]),
    group(t('SETTINGS_SECTION_AUTO_PLAY'), [
      sw('autoplayNext', t('SETTINGS_BINGE'), t('SETTINGS_BINGE_DESC'), true),
      sw('prepareBeforePlay', t('SETTINGS_PREPARE'), t('SETTINGS_PREPARE_DESC'), true),
      sel('nextPopup', t('SETTINGS_NEXT_VIDEO_POPUP_DURATION'), t('SETTINGS_NEXT_POPUP_DESC'), [[0, t('OFF')], [10, secs(10)], [15, secs(15)], [20, secs(20)], [30, secs(30)]], s.nextPopup ?? 15, true),
      sel('introSkip', t('SETTINGS_INTRO_SKIP'), '', [['auto', t('INTRO_AUTO')], ['button', t('INTRO_BUTTON')], ['off', t('OFF')]], s.introSkip || 'auto'),
    ]),
    group(t('SETTINGS_SECTION_ADVANCED'), [
      sel('player', t('SETTINGS_DEFAULT_PLAYER'), '', [['media3', t('PLAYER_MEDIA3')], ['mpv', t('PLAYER_MPV')], ['vlc', t('PLAYER_VLC')], ['external', t('PLAYER_EXTERNAL')]], s.player || 'media3'),
      sw('playerFallback', t('SETTINGS_FALLBACK'), t('SETTINGS_FALLBACK_DESC'), true),
      sw('matchFrameRate', t('SETTINGS_FRAME_RATE'), t('SETTINGS_FRAME_RATE_DESC'), true),
      sw('tunneling', t('SETTINGS_TUNNELING'), t('SETTINGS_TUNNELING_DESC'), true),
    ]),
  ].join('');
  else if (settingsTab === 'streaming') body = [
    group(t('SETTINGS_NAV_STREAMING'), [
      link('#/sources', t('SETTINGS_ACCOUNT_SOURCES'), s.signedIn ? esc(s.accountEmail) : 'AtlasMedia Server, library and watch history'),
      sw('progressSync', t('SETTINGS_SYNC_PROGRESS'), t('SETTINGS_SYNC_PROGRESS_DESC'), true),
    ]),
  ].join('');
  else if (settingsTab === 'rules') body = '<div id="rules-root" class="rules-root"><p class="muted">Loading…</p></div>';
  else if (settingsTab === 'downloads') body = [
    group(t('SETTINGS_NAV_OFFLINE'), [
      sw('smartDownloads', 'Smart Downloads', 'Finish an episode and the next one downloads automatically.', false),
      sw('deleteWatched', 'Delete watched episodes', 'Free up space once you finish an episode.', false),
      sw('preferCompatible', 'Prefer compatible files', 'Only pick what this device decodes in hardware.', false),
      sw('safeAutoStreams', 'Avoid incompatible HDR in automatic playback', 'Allows compatible 4K. Skips Dolby Vision and HDR formats the display does not report.', true),
      `<div class="r"><span class="grow"><b>${t('SETTINGS_STORAGE')}</b><small>${esc(LIB.downloadDir)}${LIB.disk ? ` · ${fmt(LIB.disk.free)} free` : ''}</small></span></div>`,
      APP && window.Android.canRequestNotifications?.() ? `<button class="r setting-action" data-notifications><span class="grow"><b>Enable download notifications</b><small>See download progress in Android notifications.</small></span>${ICON.chev}</button>` : '',
    ]),
    group('Travel', [
      `<button class="r setting-action" id="prepare-trip"><span class="grow"><b>Prepare for trip</b><small>Downloads the next 3 episodes of every series you're watching, and movies in progress.</small></span>${ICON.down}</button>`,
      sw('wifiOnly', 'Download on Wi-Fi only', 'Downloads wait while you are on mobile data or a hotspot.', false),
      sw('nightOnly', 'Download overnight', 'Queued downloads start only during the night hours below.', false),
      sel('nightStart', 'Night starts', '', Array.from({ length: 24 }, (_, h) => [h, `${String(h).padStart(2, '0')}:00`]), s.nightStart ?? 1, true),
      sel('nightEnd', 'Night ends', '', Array.from({ length: 24 }, (_, h) => [h, `${String(h).padStart(2, '0')}:00`]), s.nightEnd ?? 7, true),
      sel('storageLimitGb', 'Storage limit', 'Downloads wait once AtlasMedia Player uses this much space.', [[0, 'No limit'], [16, '16 GB'], [32, '32 GB'], [64, '64 GB'], [100, '100 GB'], [200, '200 GB'], [500, '500 GB']], s.storageLimitGb ?? 0, true),
      sel('maxConcurrent', 'Downloads at the same time', 'More than one splits your connection between them.', [[1, '1'], [2, '2'], [3, '3'], [4, '4']], s.maxConcurrent ?? 1, true),
    ]),
    `<section class="settings-section"><h2 class="section-title">${t('SETTINGS_DOWNLOAD_QUALITY')}</h2><div class="set">${q.map(([v, ti, d]) => `<button class="r" data-q="${v}"><span class="grow"><b>${ti}</b><small>${d}</small></span><span class="radio ${s.quality === v ? 'on' : ''}"></span></button>`).join('')}</div></section>`,
  ].join('');
  else if (settingsTab === 'integrations') body = [
    group(t('SETTINGS_NAV_INTEGRATIONS'), [sw('episodeAlerts', t('SETTINGS_NEW_EPISODES'), t('SETTINGS_NEW_EPISODES_DESC'), false)]),
    group('Home Assistant', [
      s.signedIn ? '<div class="r"><span class="grow"><b>' + (s.nativeControl ? 'Connected through AtlasMedia Server' : 'Waiting for AtlasMedia Server') + '</b><small>Library, Discover and playback controls use the paired connection.</small></span></div>' : '',
      `<div class="r"><span class="grow"><b>Home Assistant</b><small>Sends play, pause and stop events (event type nemesis_playback) so automations can dim the lights. To control playback from Home Assistant, add the player in Home Assistant when it appears under Discovered (AtlasMedia integration, installed by the AtlasMedia Server add-on): play, pause, stop, seek, next episode, volume and play a title.</small></span></div>`,
      `<label class="r setting-select"><span class="grow"><b>Server address</b><small>For example http://192.168.1.10:8123</small></span><input id="ha-url" type="url" autocomplete="off" aria-label="Server address" value="${esc(s.homeAssistantUrl || '')}" placeholder="http://homeassistant.local:8123"></label>`,
      `<label class="r setting-select"><span class="grow"><b>Access token</b><small>Only needed without AtlasMedia Server. A long-lived access token from your Home Assistant profile, stored on this device only. Clear the server address to remove it.</small></span><input id="ha-token" type="password" autocomplete="off" aria-label="Access token" placeholder="${s.hasHomeAssistantToken ? 'Saved' : 'eyJ…'}"></label>`,
      `<label class="r setting-select"><span class="grow"><b>Device name</b><small>Shown in the events, e.g. Living Room TV</small></span><input id="ha-device" type="text" autocomplete="off" aria-label="Device name" value="${esc(s.homeAssistantDevice || '')}"></label>`,
      s.homeAssistantUrl && s.hasHomeAssistantToken ? `<button class="r setting-action" id="ha-test"><span class="grow"><b>Send a test event</b></span>${ICON.chev}</button>` : '',
    ]),
  ].join('');
  else if (settingsTab === 'remote') body = `<div id="remote-page" class="remote-settings-page"><p class="muted">${esc(t('LOADING'))}</p></div>`;
  else if (settingsTab === 'apps') body = [
    group(t('SETTINGS_APPS_PAGE_SECTION'), [
      sw('myAppsShowRecent', t('SETTINGS_APPS_SHOW_RECENT'), t('SETTINGS_APPS_SHOW_RECENT_DESC'), true),
      sw('myAppsShowAll', t('SETTINGS_APPS_SHOW_ALL'), t('SETTINGS_APPS_SHOW_ALL_DESC'), true),
    ]),
    `<div id="apps-settings" class="apps-settings"><p class="muted">${esc(t('LOADING'))}</p></div>`,
  ].join('');
  else body = [
    group(t('SETTINGS_ABOUT'), [
      link('#/about', t('SETTINGS_ABOUT_APP'), t('SETTINGS_ABOUT_DESC')),
      link('#/diagnostics', 'Error log', 'Review recent errors on this device.'),
      link('#/sync-log', 'Subtitle sync log', 'Every automatic subtitle timing step on this device.'),
      APP ? `<button class="r setting-action" id="check-update"><span class="grow"><b>${t('SETTINGS_CHECK_UPDATES')}</b><small>${t('SETTINGS_CHECK_UPDATES_DESC')}</small></span>${ICON.chev}</button>` : '',
      APP ? `<label class="r setting-select"><span class="grow"><b>GitHub token for updates</b><small>Only needed while the AtlasMedia Player repository is private: a fine-grained token with read-only access to its contents. Stored on this device only; leave empty to remove.</small></span>
        <input id="update-token" type="password" autocomplete="off" aria-label="GitHub token for updates" placeholder="${s.hasUpdateToken ? 'Saved' : 'github_pat_…'}"></label>` : '',
      APP ? sw('autoUpdate', t('SETTINGS_AUTO_UPDATE'), t('SETTINGS_AUTO_UPDATE_DESC'), true) : '',
    ]),
  ].join('');
  $('#app').innerHTML = `${pageHeader(t('SETTINGS_LABEL'), { brand: true, detail: APP ? `${t('SETTINGS_VERSION')} ${window.Android.version()}` : '' })}
    <div class="page settings-page"><nav class="settings-tabs" aria-label="${esc(t('SETTINGS_LABEL'))}">${tabs.map(([k, label]) =>
      `<button class="settings-tab${k === settingsTab ? ' on' : ''}" data-settings-tab="${k}" aria-current="${k === settingsTab ? 'page' : 'false'}">${t(label)}</button>`).join('')}</nav>
    <div class="settings-grid">${body}</div></div>`;
  restore();
  if (settingsTab === 'remote') drawRemoteButtons();
  if (settingsTab === 'apps') {
    drawAppsSettings();
    if (focusAppsTab) { focusAppsTab = false; $('[data-settings-tab="apps"]')?.focus({ preventScroll: true }); }
  }
  document.querySelectorAll('[data-settings-tab]').forEach((b) => {
    b.onclick = () => { settingsTab = b.dataset.settingsTab; drawSettings(); $(`[data-settings-tab="${settingsTab}"]`)?.focus(); };
  });
  if (settingsTab === 'general') { drawRemoteSetup(); drawHomeStatus(); drawWifiLock(); }
  if (settingsTab === 'rules') drawStreamRules();
  document.querySelectorAll('[data-theme-choice]').forEach((b) => b.onclick = () => {
    localStorage.setItem(THEME_KEY, b.dataset.themeChoice); applyTheme();
    document.querySelectorAll('[data-theme-choice]').forEach((o) => o.setAttribute('aria-pressed', String(o === b)));
  });
  const glassRange = $('#glass-transparency');
  if (glassRange) {
    const output = $('#glass-transparency-value');
    const paintGlassRange = () => { const v = Number(glassRange.value); if (output) output.textContent = `${v}%`; applyGlass({ glassTransparency: v }); };
    glassRange.oninput = paintGlassRange;
    glassRange.onchange = async () => {
      const value = Number(glassRange.value); paintGlassRange();
      try { Object.assign(s, await api('/api/config', { glassTransparency: value })); toast(t('TOAST_SAVED')); }
      catch (e) { toast(e.message); applyGlass({ glassTransparency: s.glassTransparency ?? GLASS_TRANSPARENCY_DEFAULT }); if (output) output.textContent = `${s.glassTransparency ?? GLASS_TRANSPARENCY_DEFAULT}%`; glassRange.value = s.glassTransparency ?? GLASS_TRANSPARENCY_DEFAULT; }
    };
  }
  const glassColorInput = $('#glass-color');
  const saveGlassColor = async (hex, focusTarget) => {
    const color = String(hex || '').toLowerCase();
    applyGlass({ glassColor: color });
    if (glassColorInput) glassColorInput.value = color;
    document.querySelectorAll('[data-glass-color]').forEach((o) => o.setAttribute('aria-pressed', String((o.dataset.glassColor || '').toUpperCase() === color.toUpperCase())));
    try {
      Object.assign(s, await api('/api/config', { glassColor: color }));
      focusTarget?.focus?.({ preventScroll: true });
      toast(t('TOAST_SAVED'));
    } catch (e) {
      toast(e.message);
      applyGlass({ glassColor: s.glassColor || GLASS_COLOR_DEFAULT });
    }
  };
  document.querySelectorAll('[data-glass-color]').forEach((b) => b.onclick = () => saveGlassColor(b.dataset.glassColor, b));
  if (glassColorInput) {
    glassColorInput.oninput = () => applyGlass({ glassColor: glassColorInput.value });
    glassColorInput.onchange = () => saveGlassColor(glassColorInput.value, glassColorInput);
  }
  $('#saver-preview')?.addEventListener('click', () => window.screenSaverPreview?.());
  $('#screen-pin')?.addEventListener('click', () => window.Android.setScreenPinned(!window.Android.isScreenPinned()));
  bindAudioLanguage(s);
  const saveSources = async (list, focus) => {
    try {
      Object.assign(s, await api('/api/config', { subtitleSources: list }));
      drawSettings();
      requestAnimationFrame(() => { const el = $(focus); if (el && !el.disabled) navigation.focus(el); else navigation.focus($('#source-add')); });
    } catch (e) { toast(e.message); }
  };
  const target = s.translationLanguage || s.subtitleLanguage || 'eng';
  const current = () => (s.subtitleSources || []).filter(code => code !== target);
  document.querySelectorAll('[data-source-move]').forEach((button) => {
    button.onclick = () => {
      const list = current(); const code = button.dataset.sourceMove; const i = list.indexOf(code); const j = i + Number(button.dataset.dir);
      if (i < 0 || j < 0 || j >= list.length) return;
      [list[i], list[j]] = [list[j], list[i]];
      saveSources(list, `[data-source-move="${code}"][data-dir="${button.dataset.dir}"]`);
    };
  });
  document.querySelectorAll('[data-source-remove]').forEach((button) => {
    button.onclick = () => saveSources(current().filter(code => code !== button.dataset.sourceRemove), '[data-source-remove]');
  });
  $('#source-add')?.addEventListener('click', () => {
    const list = current();
    const choices = Object.entries(s.translationLanguages || {}).filter(([code]) => code !== target && !list.includes(code));
    if (!choices.length) { toast('All languages are already added.'); return; }
    sheetClosed = null;
    sheet(`<h3>Add a source language</h3><div class="filter-options">${choices.map(([code, name]) =>
      `<button class="opt" data-add-source="${code}"><span class="opt-gap"></span><span>${esc(name)}</span></button>`).join('')}</div>`);
    navigation.focus($('#sheet .opt'));
    document.querySelectorAll('#sheet [data-add-source]').forEach((option) => {
      option.onclick = () => { closeSheet(); saveSources([...current(), option.dataset.addSource], `[data-source-remove="${option.dataset.addSource}"]`); };
    });
  });
  document.querySelectorAll('[data-swatch]').forEach((b) => b.onclick = () => {
    const select = $('select[data-cfg="subColor"]');
    if (!select || select.value === b.dataset.swatch) return;
    select.value = b.dataset.swatch; select.onchange?.();
  });
  document.querySelectorAll('select[data-cfg]').forEach((select) => {
    select.onchange = async () => {
      const key = select.dataset.cfg;
      const value = select.dataset.num ? Number(select.value) : select.value;
      select.disabled = true;
      try {
        const saved = await api('/api/config', { [key]: value });
        Object.assign(s, saved);
        if (['uiLanguage', 'uiZoom', 'subSize', 'subColor', 'subBackground', 'subOutline', 'translationLanguage'].includes(key)) {
          applyInterface(s);
          drawSettings();
          $(`select[data-cfg="${key}"]`)?.focus();
        }
        toast(t('TOAST_SAVED'));
      } catch (error) {
        toast(error.message);
      } finally {
        select.disabled = false;
        // A disabled field loses focus; without this the remote would start again from the top of the page.
        if (select.isConnected && document.activeElement === document.body) select.focus({ preventScroll: true });
      }
    };
  });
  const trip = $('#prepare-trip');
  if (trip) trip.onclick = async () => {
    trip.disabled = true;
    try {
      const r = await api('/api/trip', { episodes: 3 });
      toast(r.queued ? `Preparing for the trip: ${r.queued} downloads queued` : 'Nothing new to download');
    } catch (e) { toast(e.message); } finally { trip.disabled = false; }
  };
  for (const [id, key] of [['#ha-url', 'homeAssistantUrl'], ['#ha-device', 'homeAssistantDevice']]) {
    const input = $(id);
    if (input) input.onchange = async () => {
      const value = input.value.trim();
      // Without an address the token is useless, so clearing the address removes both.
      const forget = key === 'homeAssistantUrl' && !value;
      try {
        Object.assign(s, await api('/api/config', { [key]: value, ...(forget && { homeAssistantToken: '' }) }));
        toast('Saved');
        if (forget) drawSettings();
      } catch (e) { toast(e.message); }
    };
  }
  const haToken = $('#ha-token');

  if (haToken) haToken.onchange = async () => {
    try {
      const saved = await api('/api/config', { homeAssistantToken: haToken.value.trim() });
      s.hasHomeAssistantToken = saved.hasHomeAssistantToken; haToken.value = '';
      haToken.placeholder = saved.hasHomeAssistantToken ? 'Saved' : 'eyJ…';
      toast('Saved'); drawSettings();
    } catch (e) { toast(e.message); }
  };
  const haTest = $('#ha-test');
  if (haTest) haTest.onclick = async () => { try { const r = await api('/api/ha/test', {}); toast(r.ok ? 'Home Assistant received the test event' : (r.error || 'Home Assistant did not answer')); } catch (e) { toast(e.message); } };
  const tokenInput = $('#update-token');
  if (tokenInput) tokenInput.onchange = async () => {
    try {
      const saved = await api('/api/config', { updateToken: tokenInput.value.trim() });
      s.hasUpdateToken = saved.hasUpdateToken; tokenInput.value = '';
      tokenInput.placeholder = saved.hasUpdateToken ? 'Saved' : 'github_pat_…';
      toast(saved.hasUpdateToken ? 'GitHub token saved' : 'GitHub token removed');
    } catch (e) { toast(e.message); }
  };
  const updateButton = $('#check-update');
  if (updateButton) updateButton.onclick = async () => {
    updateButton.disabled = true;
    try {
      const u = await api('/api/update?force=1');
      if (u.available) updateSheet(u);
      else toast(`You have the latest version (${u.current})`);
    } catch (e) { toast(e.message); } finally { updateButton.disabled = false; }
  };
  const notifications = $('[data-notifications]');
  if (notifications) notifications.onclick = () => window.Android.requestNotifications();
  document.querySelectorAll('[data-t]').forEach((b) => {
    b.onclick = async () => {
      const k = b.dataset.t;
      const defaultOn = ['prepareBeforePlay', 'autoOnlineSubs', 'safeAutoStreams', 'progressiveSeek', 'autoplayNext', 'playerFallback', 'matchFrameRate', 'tunneling', 'progressSync', 'autoUpdate', 'navSounds', 'myAppsShowRecent', 'myAppsShowAll', 'homeReturnHome', 'homeBackStays'].includes(k);
      const enabled = defaultOn ? LIB.settings[k] === false : !LIB.settings[k];
      try {
        await api('/api/config', { [k]: enabled });
        if (k === 'episodeAlerts' && enabled && APP && window.Android.canRequestNotifications?.()) window.Android.requestNotifications();
        await loadLibrary();
        drawSettings();
        $(`[data-t="${k}"]`)?.focus();
      } catch (e) { toast(e.message); }
    };
  });
  document.querySelectorAll('[data-q]').forEach((b) => {
    b.onclick = async () => { try { await api('/api/config', { quality: b.dataset.q }); await loadLibrary(); drawSettings(); } catch (e) { toast(e.message); } };
  });
}

/** Settings › General › Home screen: shows whether AtlasMedia is the default Home app and opens Android's chooser. */
async function drawHomeStatus(focus = false) {
  const box = $('#home-screen-set');
  if (!box) return;
  let st;
  try { st = await api('/api/home/status'); } catch (e) {
    box.innerHTML = `<div class="r"><span class="grow muted">${esc(t('HOME_SCREEN_UNAVAILABLE'))}</span></div>`;
    return;
  }
  if (!box.isConnected) return;
  const current = !!st.home;
  const title = current ? t('HOME_SCREEN_CURRENT') : t('HOME_SCREEN_SET');
  const desc = current ? t('HOME_SCREEN_CURRENT_DESC')
    : (st.label ? `${t('HOME_SCREEN_OTHER', { name: st.label })} · ` : '') + t('HOME_SCREEN_SET_DESC');
  box.innerHTML = `<button class="r setting-action home-screen-row" id="home-screen-action" aria-pressed="${current}">
    <span class="grow"><b>${esc(title)}</b><small>${esc(desc)}</small></span><span class="switch ${current ? 'on' : ''}" aria-hidden="true"></span></button>`;
  const action = $('#home-screen-action', box);
  action.onclick = async () => {
    try {
      await api('/api/home/request', {});
      if (!current) toast(t('HOME_SCREEN_CHOOSE'));
      setTimeout(() => drawHomeStatus(true), 1000);
    } catch (e) { toast(e.message); }
  };
  if (focus) action.focus({ preventScroll: true });
}

/** Settings → General → Wi-Fi access point lock: pins the TV to one access point with a network suggestion. */
async function drawWifiLock(focusId) {
  const box = $('#wifi-lock-set');
  if (!box) return;
  let st;
  try { st = await api('/api/wifi/lock'); } catch (e) {
    if (box.isConnected) box.innerHTML = `<div class="r"><span class="grow muted">${esc(t('WIFI_LOCK_UNAVAILABLE'))}</span></div>`;
    return;
  }
  if (!box.isConnected) return;
  const ssid = st.ssid || '';
  const bssid = st.bssid || '';
  let status;
  if (st.state === 'locked') status = t('WIFI_LOCK_STATE_LOCKED', { ssid, bssid, rssi: st.rssi != null ? `${st.rssi} dBm` : '' });
  else if (st.state === 'active') status = t('WIFI_LOCK_STATE_ACTIVE', { ssid, bssid });
  else if (st.state === 'other_ap') status = t('WIFI_LOCK_STATE_OTHER_AP', { ssid, bssid: st.connectedBssid || '?', want: bssid });
  else if (st.state === 'error' && st.error) status = st.error;
  else status = t({ off: 'WIFI_LOCK_STATE_OFF', incomplete: 'WIFI_LOCK_STATE_INCOMPLETE', pending_approval: 'WIFI_LOCK_STATE_PENDING', rejected: 'WIFI_LOCK_STATE_REJECTED', missing: 'WIFI_LOCK_STATE_MISSING', waiting: 'WIFI_LOCK_STATE_WAITING' }[st.state] || 'WIFI_LOCK_STATE_OFF');
  box.innerHTML = `
    <button class="r setting-action" id="wifi-lock-toggle" aria-pressed="${!!st.enabled}"><span class="grow"><b>${esc(t('WIFI_LOCK_TOGGLE'))}</b><small>${esc(status)}</small></span><span class="switch ${st.enabled ? 'on' : ''}" aria-hidden="true"></span></button>
    <label class="r setting-select"><span class="grow"><b>${esc(t('WIFI_LOCK_SSID'))}</b><small>${esc(t('WIFI_LOCK_SSID_DESC'))}</small></span><input id="wifi-lock-ssid" type="text" autocomplete="off" value="${esc(ssid)}" placeholder="Fletouris5G" aria-label="${esc(t('WIFI_LOCK_SSID'))}"></label>
    <label class="r setting-select"><span class="grow"><b>${esc(t('WIFI_LOCK_BSSID'))}</b><small>${esc(t('WIFI_LOCK_BSSID_DESC'))}</small></span><input id="wifi-lock-bssid" type="text" autocomplete="off" value="${esc(bssid)}" placeholder="F4:2D:06:7F:E1:28" aria-label="${esc(t('WIFI_LOCK_BSSID'))}"></label>
    <label class="r setting-select"><span class="grow"><b>${esc(t('WIFI_LOCK_PASSWORD'))}</b><small>${esc(t('WIFI_LOCK_PASSWORD_DESC'))}</small></span><input id="wifi-lock-password" type="password" autocomplete="off" placeholder="${st.hasPassword ? esc(t('WIFI_LOCK_PASSWORD_SAVED')) : ''}" aria-label="${esc(t('WIFI_LOCK_PASSWORD'))}"></label>
    <button class="r setting-action" id="wifi-lock-settings"><span class="grow"><b>${esc(t('WIFI_LOCK_OPEN_SETTINGS'))}</b><small>${esc(t('WIFI_LOCK_OPEN_SETTINGS_DESC'))}</small></span>${ICON.chev}</button>
    <div class="r setting-note"><span class="grow"><small>${esc(t('WIFI_LOCK_HELP'))}</small></span></div>`;
  const save = async (body, id) => {
    try {
      const next = await api('/api/wifi/lock', body);
      await drawWifiLock(id);
      toast(t('TOAST_SAVED'));
      if (next.state === 'error' && next.error) toast(next.error);
    } catch (e) { toast(e.message); await drawWifiLock(id); }
  };
  const toggle = $('#wifi-lock-toggle', box);
  if (toggle) toggle.onclick = () => save({ enabled: !st.enabled }, 'wifi-lock-toggle');
  for (const [id, key] of [['#wifi-lock-ssid', 'ssid'], ['#wifi-lock-bssid', 'bssid']]) {
    const input = $(id, box);
    if (input) input.onchange = () => save({ [key]: input.value }, id.slice(1));
  }
  const pw = $('#wifi-lock-password', box);
  if (pw) pw.onchange = () => { if (pw.value) save({ password: pw.value }, 'wifi-lock-password'); };
  const settings = $('#wifi-lock-settings', box);
  if (settings) settings.onclick = async () => { try { await api('/api/wifi/lock/settings', {}); } catch (e) { toast(e.message); } };
  if (focusId) requestAnimationFrame(() => $('#' + focusId, box)?.focus({ preventScroll: true }));
}

route(/^\/config-master$/, async () => {
  $('#app').innerHTML = `${pageHeader('Config Master', { back: '#/settings' })}<div class="page config-master" id="config-master-content"></div>`;
  const box = $('#config-master-content');
  const endpoint = '/api/config-replication';
  const showDiscovered = (s) => {
    const list = $('#discovered-masters', box);
    if (!list) return;
    const addresses = s.discovered || [];
    if (list.dataset.addresses === addresses.join(' ')) return;
    list.dataset.addresses = addresses.join(' ');
    list.innerHTML = addresses.map(ip => `<button class="btn grey" type="button" data-server-ip="${esc(ip)}">${esc(ip)}</button>`).join('');
    list.hidden = addresses.length === 0;
    list.querySelectorAll('[data-server-ip]').forEach(button => button.onclick = () => {
      $('#master-ip', box).value = button.dataset.serverIp;
      $('#follower-key', box).focus();
    });
  };
  const show = (s) => {
    if (!box.isConnected) return;
    const paired = s.mode === 'follower';
    const server = s.mode === 'master';
    box.innerHTML = `<section class="set config-section">
      <div class="r"><span class="grow"><b>${server ? 'This device is the settings server' : paired ? (s.server ? 'Settings server · ' + esc(s.server) : 'Looking for a settings server') : 'Connect to a settings server'}</b><small id="config-sync-result" role="status">${esc(s.status || (s.ok === false ? 'Sync failed' : ''))}</small></span></div>
      ${paired ? `<div class="config-actions">
        <button class="btn primary" id="download-master-settings">Download latest server settings</button>
        <p class="muted small">Apply the server’s shared settings to this device.</p>
        <div class="row-actions">
          <button class="btn grey" id="sync-master-now">Sync this device’s backup</button>
          ${s.deviceBackups ? '<button class="btn grey" id="restore-device-settings">Restore this device’s backup</button>' : ''}
        </div>
      </div>` : ''}
      ${s.mode === 'master' ? `<div class="r"><span class="grow"><b>Current IP</b><small>${esc(s.addresses.join(' · ') || 'Connect to your local network')}</small></span></div>
        <div class="r"><span class="grow"><b>Backup folder</b><small>${esc(s.backupFolder || '')}</small><small>${s.serverBackup ? 'Server backup saved · ' : ''}${Number(s.clientBackups || 0)} client backups</small></span></div>
        <div class="r config-field"><label for="master-key" class="grow"><b>Pairing key</b><small>Enter this once on each client.</small></label><input id="master-key" type="password" class="ta" readonly value="${esc(s.pairingKey)}"><button class="btn grey" id="reveal-key">Show</button></div>` : ''}
      </section>
      ${server ? '' : `<details class="set config-section" ${paired ? '' : 'open'}>
        <summary>${paired ? 'Connection settings' : 'Pair this device'}</summary>
        <form id="follow-master">
        <div class="r config-field"><label for="master-ip" class="grow">Server IP address <small>Choose a discovered server or leave this blank to find one automatically.</small></label><input id="master-ip" class="ta" type="text" inputmode="decimal" value="${esc(s.preferredServer ?? s.server)}" placeholder="Automatic"></div>
        <div class="row-actions" id="discovered-masters" aria-label="Discovered servers" hidden></div>
        <div class="r config-field"><label for="follower-key" class="grow">Pairing key</label><input id="follower-key" class="ta" type="password" autocomplete="off" ${paired ? 'placeholder="Stored on this device"' : 'required'}></div>
        <div class="config-actions"><button class="btn primary" type="submit">${paired ? 'Save connection' : 'Pair and enroll'}</button></div>
      </form></details>`}
      <div class="row-actions">
        ${s.mode === 'off' ? '<button class="btn grey" id="enable-master">Make this the Config Master</button>' : '<button class="btn grey" id="stop-config-sync">Turn off sharing</button>'}
        ${s.mode === 'master' ? '<button class="btn grey" id="rotate-master-key">Replace pairing key</button>' : ''}
      </div>`;
    showDiscovered(s);
    const send = async (path, body) => {
      const result = $('#config-sync-result', box);
      const buttons = [...box.querySelectorAll('button')];
      buttons.forEach(button => { button.disabled = true; });
      result.textContent = 'Working…';
      try { show(await api(path, body)); } catch (e) {
        result.textContent = e.message;
      } finally {
        buttons.forEach(button => { button.disabled = false; });
      }
    };
    $('#follow-master', box)?.addEventListener('submit', (e) => {
      e.preventDefault();
      send(endpoint, { mode: 'follower', server: $('#master-ip', box).value, pairingKey: $('#follower-key', box).value });
    });
    $('#enable-master', box)?.addEventListener('click', () => send(endpoint, { mode: 'master' }));
    $('#stop-config-sync', box)?.addEventListener('click', () => send(endpoint, { mode: 'off' }));
    $('#rotate-master-key', box)?.addEventListener('click', () => send(endpoint, { mode: 'master', rotate: true }));
    $('#sync-master-now', box)?.addEventListener('click', () => send(endpoint + '/pull', {}));
    $('#download-master-settings', box)?.addEventListener('click', () => send(endpoint + '/pull', { download: true }));
    $('#restore-device-settings', box)?.addEventListener('click', () => send(endpoint + '/pull', { restore: true }));
    $('#reveal-key', box)?.addEventListener('click', (e) => {
      const field = $('#master-key', box);
      field.type = field.type === 'password' ? 'text' : 'password';
      e.currentTarget.textContent = field.type === 'password' ? 'Show' : 'Hide';
    });
  };
  try { show(await api(endpoint + '/status', {})); } catch (e) { if (box.isConnected) box.textContent = e.message; }
  const discoveryRefresh = setInterval(async () => {
    if (!box.isConnected) return clearInterval(discoveryRefresh);
    try { showDiscovered(await api(endpoint)); } catch (_) { /* Network changes will be retried on the next refresh. */ }
  }, 2500);
});

// ---------------------------------------------------------------- About
route(/^\/about$/, async () => {
  $('#app').innerHTML = `${pageHeader('About AtlasMedia Player', { back: '#/settings' })}<div class="page about-page">
    <section class="about-card"><img src="/icon-192.png" alt=""><div><h2>AtlasMedia Player</h2><p>Android media library and player</p></div></section>
    <section class="settings-section"><h2 class="section-title">Installed build</h2><dl class="set about-build" id="build-fields" aria-live="polite"><div class="r"><dt>Version</dt><dd>${APP ? esc(window.Android.version()) : 'Loading…'}</dd></div></dl></section>
    <section class="settings-section"><h2 class="section-title">Release notes</h2><div class="set">
      <div class="r"><span class="grow"><b>Keyboard navigation</b><small>Use the arrows to move between controls. Press Left at the edge of a row for the main menu, Enter to open, and Escape to close.</small></span></div>
      <div class="r"><span class="grow"><b>Streaming services</b><small>Discover includes US movie and series catalogs from eight streaming services.</small></span></div>
      <div class="r"><span class="grow"><b>Build information</b><small>The installed version and Android build number are available here.</small></span></div>
    </div></section>
    <section class="settings-section"><h2 class="section-title">License</h2><div class="set">
      <div class="r"><span class="grow"><b>Free software, GPL-3.0</b><small>AtlasMedia Player is free software under the GNU General Public License version 3 or later, with no warranty. Source code: github.com/jfle/Nemesis. Third-party components (Media3, FFmpeg decoder, LibVLC, mpv, OkHttp, NanoHTTPD, jcifs-ng, Eclipse Paho, ZXing, Silero VAD and others) keep their own licenses; their notices ship with the app.</small></span></div>
    </div></section>
    <section class="settings-section"><h2 class="section-title">Credits</h2><div class="set">
      <div class="r tmdb-credit"><img src="/tmdb-logo.svg" alt="TMDB" width="40" height="40"><span class="grow"><b>The Movie Database (TMDB)</b><small>This product uses the TMDB API but is not endorsed or certified by TMDB. Streaming availability is provided by JustWatch.</small></span></div>
    </div></section></div>`;
  const fields = $('#build-fields');
  try {
    const info = await api('/api/build-info');
    if (fields.isConnected) fields.innerHTML = [
      ['Version', info.version], ['Build number', info.build], ['Build type', info.buildType === 'debug' ? 'Development' : 'Release']
    ].map(([label, value]) => `<div class="r"><dt>${label}</dt><dd>${esc(value)}</dd></div>`).join('');
  } catch {
    if (fields.isConnected) fields.insertAdjacentHTML('beforeend', '<div class="r"><dt>Build details</dt><dd>Unavailable</dd></div>');
  }
});

// ---------------------------------------------------------------- AI subtitles (tablet-side translation)
const diagnosticDate = (ms) => new Date(ms).toLocaleString();
function diagnosticDuration(ms) {
  const seconds = ms / 1000;
  if (seconds < 60) return `${seconds.toFixed(1)} s`;
  return `${Math.floor(seconds / 60)} min ${Math.floor(seconds % 60)} s`;
}

route(/^\/ai\/history$/, async () => {
  const runs = await api('/api/ai/history');
  if (location.hash !== '#/ai/history') return;
  const providers = [['cloud', 'AtlasMedia Server']];
  const totals = providers.map(([key, label]) => {
    const active = runs.filter(run => run[key].attempts > 0);
    const cues = active.reduce((sum, run) => sum + run[key].cues, 0);
    const ms = active.reduce((sum, run) => sum + run[key].ms, 0);
    return `<div class="r" tabindex="0"><span class="grow"><b>${label}</b><small>${active.length} ${active.length === 1 ? 'run' : 'runs'} · ${cues} cues · ${diagnosticDuration(ms)} request time</small></span></div>`;
  }).join('');
  const recent = runs.map(run => {
    const usage = providers.filter(([key]) => run[key].attempts).map(([key, label]) => {
      const { cues, ms, attempts } = run[key];
      return `<small>${label} · ${cues} cues · ${diagnosticDuration(ms)} request time · ${attempts} ${attempts === 1 ? 'attempt' : 'attempts'}</small>`;
    }).join('');
    return `<div class="r" tabindex="0"><span class="grow"><b>${esc(diagnosticDate(run.date))}</b>
      <small>${esc(run.status)} · ${run.cues} source cues · ${diagnosticDuration(run.ms)} elapsed</small>
      ${usage || '<small>No provider reached</small>'}</span></div>`;
  }).join('');
  $('#app').innerHTML = `${pageHeader('Translation history', { back: '#/ai' })}<div class="page">
    ${runs.length ? `<h2 class="section-title">Provider totals</h2><div class="set">${totals}</div>
      <p class="muted small">Totals cover up to 100 recent runs. Request time is the round trip to AtlasMedia Server.</p>
      <h2 class="section-title">Recent runs</h2><div class="set">${recent}</div>`
    : '<p class="muted">New subtitle translations will appear here after they finish.</p>'}
  </div>`;
});

route(/^\/diagnostics$/, async () => {
  const entries = await api('/api/diagnostics/errors');
  if (location.hash !== '#/diagnostics') return;
  const rows = entries.map(entry => {
    const metadata = [diagnosticDate(entry.date), `v${entry.version}`, entry.type,
      entry.code == null ? '' : `Code ${entry.code}`].filter(Boolean).map(esc).join(' · ');
    const description = `<span class="grow"><b>${esc(entry.event)}</b><small>${metadata}</small></span>`;
    return entry.frames?.length
      ? `<details class="diagnostic-entry"><summary class="r">${description}${ICON.chev}</summary><pre>${esc(entry.frames.join('\n'))}</pre></details>`
      : `<div class="r" tabindex="0">${description}</div>`;
  }).join('');
  $('#app').innerHTML = `${pageHeader('Error log', { back: '#/settings' })}<div class="page">
    <p class="muted">${entries.length ? 'Showing up to 200 recent errors on this device.' : 'No errors recorded yet.'}</p>
    ${rows ? `<div class="set">${rows}</div>` : ''}
  </div>`;
});

route(/^\/sync-log$/, async () => {
  const entries = await api('/api/diagnostics/sync');
  if (location.hash !== '#/sync-log') return;
  const skip = new Set(['date', 'version', 'engine', 'step']);
  const rows = entries.map(entry => {
    const details = Object.keys(entry).filter(k => !skip.has(k)).map(k => `${k} ${entry[k]}`).join(' · ');
    const metadata = [diagnosticDate(entry.date), `v${entry.version}`, entry.engine].filter(Boolean).map(esc).join(' · ');
    return `<div class="r" tabindex="0"><span class="grow"><b>${esc(entry.step)}</b><small>${metadata}${details ? '<br>' + esc(details) : ''}</small></span></div>`;
  }).join('');
  $('#app').innerHTML = `${pageHeader('Subtitle sync log', { back: '#/settings' })}<div class="page">
    <p class="muted">${entries.length ? 'Newest first, up to 400 steps on this device.' : 'No subtitle timing recorded yet.'}</p>
    ${rows ? `<div class="set">${rows}</div>` : ''}
  </div>`;
});

route(/^\/ai$/, async () => {
  const c = await api('/api/ai/config');
  if (location.hash !== '#/ai') return;
  const modes = [['fallback', 'Automatic', 'Translate when no usable subtitle in your language is available.'], ['manual', 'Only when I ask', 'Use the "Generate AI subtitles" button on a download.'], ['off', 'Off', 'Never translate on this device.']];
  const providers = (c.providers || []).filter(p => p.enabled && p.hasKey);
  const describe = (p) => p.label + (p.model ? ' · ' + p.model : '');
  const status = providers.length
    ? `Translations run on AtlasMedia Server: ${providers.map(describe).join(' → ')}`
    : (c.message || 'No translation provider is configured on AtlasMedia Server yet.');
  $('#app').innerHTML = `${pageHeader('AI subtitles', { back: '#/settings' })}<div class="page">
    <div class="set"><a class="r" href="#/ai/history"><span class="grow"><b>Translation history</b><small>Timings and recent runs for this device.</small></span>${ICON.chev}</a></div>
    <div class="section-title">When to translate</div>
    <div class="set">${modes.map(([k, t, d]) => `<button class="r" data-mode="${k}"><span class="grow"><b>${t}</b><small>${d}</small></span><span class="radio ${c.mode === k ? 'on' : ''}"></span></button>`).join('')}</div>
    <div class="section-title">Providers, in order</div>
    <div class="set">${providers.length
      ? providers.map((p, i) => `<div class="r" tabindex="0"><span class="grow"><b>${i + 1}. ${esc(describe(p))}</b><small>${p.source === 'server' ? 'Set on AtlasMedia Server' : 'Set by the profile owner'}${p.hasKey ? '' : ' · no key'}</small></span></div>`).join('')
      : '<div class="r"><span class="grow muted">No provider configured.</span></div>'}</div>
    <p class="muted">${esc(status)}</p>
    ${c.serverPage ? `<div class="row-actions"><a class="btn grey" href="${esc(c.serverPage)}" target="_blank" rel="noopener">Open AtlasMedia Server</a></div>` : ''}
    <p class="muted small">API keys and the provider order are set on AtlasMedia Server and used by every paired client. This device only chooses when to translate.</p>
  </div>`;
  document.querySelectorAll('[data-mode]').forEach((b) => {
    b.onclick = async () => {
      try {
        await api('/api/ai/config', { mode: b.dataset.mode });
        document.querySelectorAll('[data-mode]').forEach((m) => m.querySelector('.radio').classList.toggle('on', m === b));
        toast('Saved');
      } catch (e) { toast(e.message); }
    };
  });
});

// ---------------------------------------------------------------- AtlasMedia Server (library account)
/** The server card: add an address, pair with a QR code, then status, addresses, sign out and diagnostics. */
function serverBlock(st) {
  if (!st.configured) return `<div class="set server-card">
      <div id="server-found" class="server-found" role="status"><div class="r"><span class="grow muted">Looking for your AtlasMedia Server on this network…</span></div></div>
      <div class="r"><span class="grow"><b>Add your AtlasMedia Server</b><small>Not found? At home, enter its address on your network (for example 192.168.1.10). Away from home, use its Home Assistant Cloud address, or a DynDNS name or public IP with its HTTPS port (for example myhome.dyndns.org:8443). Your library and watch history live there.</small></span></div>
      <form id="server-add" class="connect-form"><label for="server-url">Server address</label>
      <input id="server-url" class="ta" type="text" inputmode="url" autocapitalize="none" spellcheck="false" placeholder="192.168.1.10:8787" required>
      <div id="server-error" class="form-error" role="alert"></div>
      <button class="btn blue" type="submit">Connect</button></form></div>
    <div id="server-cert" class="set server-card cert-card" hidden></div>`;
  const addresses = (st.addresses || []).map((a) => `<div class="r address${a.current ? ' in-use' : ''}"><span class="grow"><b>${esc(a.label)}</b><small>${a.current ? '<span class="tag next">In use</span> ' : ''}${a.pinned ? 'Own certificate (pinned) · ' : ''}${a.state === 'ok' ? (a.current ? 'Connected' : 'Reachable') : a.state === 'untested' ? 'Not checked yet' : a.state === 'certificate not trusted' ? 'Certificate not trusted or changed' : esc(a.state)}</small></span>
    ${a.pinned ? `<button class="chip" data-forget-cert="${esc(a.id)}">Forget certificate</button>` : ''}${(st.addresses || []).length > 1 ? `<button class="chip" data-remove-address="${esc(a.id)}">Remove</button>` : ''}</div>`).join('');
  const sync = st.signedIn ? `<div class="r"><span class="grow"><b>Sync</b><small>${st.lastError ? esc(st.lastError) : st.pendingChanges ? `${st.pendingChanges} change${st.pendingChanges === 1 ? '' : 's'} waiting to be sent` : 'Up to date'}${st.skippedTitles ? ` · ${st.skippedTitles} title${st.skippedTitles === 1 ? '' : 's'} without an IMDb id are not shown` : ''}</small></span></div>` : '';
  const who = st.signedIn
    ? `<div class="r"><span class="grow"><b>Signed in as ${esc(st.profile || 'your profile')}</b><small>${esc(st.server)} · your library and watch history sync with this server.</small></span></div>`
    : `<div class="r"><span class="grow"><b>${esc(st.server)}</b><small>Pair this player to use your library and watch history. Nothing is typed on the TV: scan the code with your phone and approve.</small></span></div>`;
  return `<div class="set server-card">${who}${sync}${addresses}</div>
    <div id="pairing" class="pairing" role="status" ${st.pairing ? '' : 'hidden'}></div>
    <div class="set server-card"><div class="r"><span class="grow"><b>Addresses</b><small>The player uses your home network address when it answers and switches to a remote address on its own when you are away.</small></span></div>
    <form id="server-add" class="connect-form address-forms"><label for="server-url">Home network address</label>
      <input id="server-url" class="ta" type="text" inputmode="url" autocapitalize="none" spellcheck="false" placeholder="192.168.1.10:8787">
      <button class="btn grey" type="submit">Add</button></form>
    <form id="server-add-remote" class="connect-form address-forms"><label for="server-url-remote">Remote address (DynDNS name or public IP, HTTPS). Added by itself once the server has one set up.</label>
      <input id="server-url-remote" class="ta" type="text" inputmode="url" autocapitalize="none" spellcheck="false" placeholder="myhome.dyndns.org:8443">
      <button class="btn grey" type="submit">Add</button></form>
      <div id="server-error" class="form-error" role="alert"></div></div>
    <div id="server-cert" class="set server-card cert-card" hidden></div>
    <div class="row-actions">
      ${st.signedIn ? '' : '<button class="btn blue" id="pair">Pair this player</button>'}
      <button class="btn grey" id="server-check">Check connection</button>
      ${st.signedIn ? '<button class="btn grey" id="pair">Pair again</button><button class="btn grey" id="server-signout">Sign out</button>' : ''}
      <button class="btn grey" id="server-diagnostics">Export diagnostics</button>
      <button class="btn grey" id="server-forget">Remove server</button>
    </div>`;
}

function bindServerBlock(box) {
  if (!box) return;
  const refresh = (st) => { if (box.isConnected) { box.innerHTML = serverBlock(st); bindServerBlock(box); } };
  const error = (m) => { const e = box.querySelector('#server-error'); if (e) e.textContent = m || ''; else toast(m); };
  // Adding an address. A remote server with its own (self-signed) certificate answers with its fingerprint first:
  // the user compares it with the one the server shows, and only then is that exact certificate trusted.
  const add = async (url, button, trust) => {
    const label = button?.textContent;
    if (button) { button.disabled = true; button.textContent = 'Connecting…'; }
    try {
      const st = await api('/api/server/add', trust ? { url, trust } : { url });
      if (st.certificate) return askCertificate(url, st.certificate, button, label);
      refresh(st);
    } catch (e) { error(e.message); if (button?.isConnected) { button.disabled = false; button.textContent = label; } }
  };
  const askCertificate = (url, c, button, label) => {
    if (button) { button.disabled = false; button.textContent = label; }
    const card = box.querySelector('#server-cert');
    card.hidden = false;
    card.innerHTML = `<div class="r"><span class="grow"><b>Trust this server’s certificate?</b><small>${esc(c.address)} uses its own certificate instead of one from a public authority. Check that this fingerprint is the same as the one in your AtlasMedia Server’s settings. If it is, the player trusts only this certificate for this address, and refuses it if it ever changes.</small></span></div>
      <code class="fingerprint" aria-label="Certificate fingerprint">${esc(c.fingerprint)}</code>
      <p class="muted small">${esc(c.subject || '')}${c.expires ? ` · valid until ${esc(new Date(c.expires).toLocaleDateString())}` : ''}</p>
      <div class="row-actions"><button class="btn blue" id="cert-trust">They match, trust it</button><button class="btn grey" id="cert-cancel">Cancel</button></div>`;
    card.querySelector('#cert-trust').onclick = (event) => { card.hidden = true; add(url, event.currentTarget, c.fingerprint); };
    card.querySelector('#cert-cancel').onclick = () => { card.hidden = true; card.innerHTML = ''; };
    card.querySelector('#cert-trust').focus();
  };
  // Home Assistant announces itself on the network; the AtlasMedia Server add-on answers on the same host.
  const found = box.querySelector('#server-found');
  if (found && !found.dataset.searched) {
    found.dataset.searched = '1';
    api('/api/server/discover').then((r) => {
      if (!found.isConnected) return;
      const servers = (r.servers || []).filter((x) => !x.known);
      found.innerHTML = servers.length ? servers.map((x) => `<div class="r"><span class="grow"><b>Found: ${esc(x.name || 'AtlasMedia Server')}</b><small>Home Assistant at ${esc(x.host)}</small></span><button class="btn blue" data-found-url="${esc(x.url)}">Connect</button></div>`).join('')
        : '<div class="r"><span class="grow muted">No AtlasMedia Server found on this network. Enter its address below.</span></div>';
      found.querySelectorAll('[data-found-url]').forEach((b) => { b.onclick = () => add(b.dataset.foundUrl, b); });
      navigation.focus(found.querySelector('[data-found-url]') || box.querySelector('#server-url'));
    }).catch(() => { if (found.isConnected) found.innerHTML = ''; });
  } else if (!found && !box.dataset.searched && APP) {
    // Already paired: a home address found for this same server is added by itself.
    box.dataset.searched = '1';
    api('/api/server/discover').then((r) => { if (box.isConnected && r.status && (r.servers || []).some((x) => x.known)) refresh(r.status); }).catch(() => {});
  }
  [['#server-add', '#server-url'], ['#server-add-remote', '#server-url-remote']].forEach(([f, i]) => {
    const form = box.querySelector(f);
    if (form) form.onsubmit = (event) => {
      event.preventDefault();
      const url = box.querySelector(i).value.trim();
      if (url) add(url, form.querySelector('button[type=submit]'));
    };
  });
  box.querySelectorAll('[data-forget-cert]').forEach((b) => b.onclick = async () => {
    if (!confirm('Forget the trusted certificate for this address? The player asks again the next time you add it.')) return;
    try { refresh(await api('/api/server/address/forget-certificate', { id: b.dataset.forgetCert })); } catch (e) { toast(e.message); }
  });
  box.querySelectorAll('[data-remove-address]').forEach((b) => b.onclick = async () => {
    try { refresh(await api('/api/server/address/remove', { id: b.dataset.removeAddress })); } catch (e) { toast(e.message); }
  });
  const on = (id, fn) => { const b = box.querySelector(id); if (b) b.onclick = fn; };
  on('#server-check', async (event) => { event.currentTarget.disabled = true; try { refresh(await api('/api/server/connect', {})); } catch (e) { toast(e.message); } });
  on('#server-signout', async () => {
    if (!confirm('Sign this player out of your AtlasMedia Server? It stops syncing until you pair it again.')) return;
    try { LIB = null; resetAccountCache(); refresh(await api('/api/server/signout', {})); } catch (e) { toast(e.message); }
  });
  on('#server-forget', async () => {
    if (!confirm('Remove this server from the player?')) return;
    try { LIB = null; resetAccountCache(); refresh(await api('/api/server/forget', {})); } catch (e) { toast(e.message); }
  });
  on('#server-diagnostics', async () => {
    try {
      const d = await api('/api/server/diagnostics');
      const a = document.createElement('a');
      a.href = URL.createObjectURL(new Blob([JSON.stringify(d, null, 2)], { type: 'application/json' }));
      a.download = 'nemesis-server-diagnostics.json'; a.click();
      setTimeout(() => URL.revokeObjectURL(a.href), 5000);
    } catch (e) { toast(e.message); }
  });
  on('#pair', async () => {
    const panel = box.querySelector('#pairing');
    const screen = location.hash;
    panel.hidden = false;
    panel.innerHTML = '<p class="muted">Getting a pairing code…</p>';
    try {
      const p = await api('/api/server/pair/start', {});
      if (!panel.isConnected) return;
      panel.innerHTML = `<div class="pair-grid">
          ${p.qr ? `<img class="pair-qr" width="240" height="240" src="${esc(p.qr)}" alt="Pairing QR code">` : ''}
          <div class="pair-text"><h3>Scan with your phone</h3>
            <p>Or open <b>${esc(p.verificationUri)}</b> and enter</p>
            <div class="pair-code" aria-label="Pairing code">${esc(p.userCode)}</div>
            <p class="muted small" id="pair-left"></p>
            ${p.link && !document.body.classList.contains('tv') ? `<a class="btn blue" id="pair-here" href="${esc(p.link)}" target="_blank" rel="noopener">Approve on this device</a>` : ''}
            <button class="btn grey" id="pair-cancel">Cancel</button></div></div>`;
      // Tablet or phone: the approval page opens in the browser; this screen keeps polling and finishes on its own.
      panel.querySelector('#pair-cancel').onclick = async () => { await api('/api/server/pair/cancel', {}).catch(() => {}); panel.hidden = true; panel.innerHTML = ''; };
      panel.querySelector('#pair-cancel').focus();
      while (panel.isConnected && screen === location.hash && !panel.hidden) {
        const left = Math.max(0, Math.round((p.expiresAt - Date.now()) / 1000));
        const label = panel.querySelector('#pair-left');
        if (label) label.textContent = `This code expires in ${Math.floor(left / 60)}:${String(left % 60).padStart(2, '0')}`;
        await new Promise((resolve) => setTimeout(resolve, 2000));
        if (!panel.isConnected || screen !== location.hash || panel.hidden) return;
        const r = await api('/api/server/pair/status', {});
        if (r.state === 'approved') {
          LIB = null; resetAccountCache();
          toast(`Paired as ${r.profile || 'your profile'}`);
          refresh(await api('/api/server/status'));
          return;
        }
        if (r.state === 'expired' || r.state === 'none') { panel.innerHTML = '<p>This code expired. Choose <b>Pair this player</b> to get a new one.</p>'; return; }
      }
    } catch (e) { if (panel.isConnected) panel.innerHTML = `<p class="form-error">${esc(e.message)}</p>`; }
  });
}

// ---------------------------------------------------------------- Embedded providers and library account
route(/^\/(sources|setup)$/, async (view) => {
  const setup = view === 'setup';
  const c = await api('/api/config');
  if (location.hash !== `#/${view}`) return;
  const hasSources = c.serverSource || c.streamProviders.length > 0;
  const server = await api('/api/server/status').catch(() => ({ configured: false, signedIn: false, addresses: [] }));
  if (location.hash !== `#/${view}`) return;
  const acct = `<div id="server-box">${serverBlock(server)}</div>`;
  const heading = setup ? (c.signedIn ? "Server connected" : "Connect your AtlasMedia Server") : "Server & sources";
  const setupPanel = setup ? `<section class="setup-panel">
    <img class="welcome-logo" src="/icon-192.png" alt="">
    <p>${c.signedIn ? (hasSources ? "Your library and download sources are ready." : "Your library is ready. Add your AIOStreams link to play and download titles.") : "Pair this player with your AtlasMedia Server to sync your library and watch history."}</p>
    ${audioLanguageField(c)}
    ${acct}<div id="out" role="status"></div>
    <div class="row-actions"><a class="btn ${c.signedIn ? "blue" : "grey"}" href="#/${c.signedIn ? "library" : "downloads"}">${c.signedIn ? "Open My Library" : "Set up later"}</a>${!hasSources ? (APP ? '<button class="btn grey" id="aio-setup-first">Set up AIOStreams</button>' : '<a class="btn grey" href="#/sources">Manage sources</a>') : ""}</div>
  </section>` : "";
  $('#app').innerHTML = `${pageHeader(heading, { back: setup ? '#/library' : '#/settings' })}<div class="page">${setup ? setupPanel : `
    <div class="section-title">AtlasMedia Server</div>${acct}<div id="out" style="margin-top:10px"></div>
    <div class="section-title">Stream source: AIOStreams</div>
    ${c.serverSource ? '<p class="muted">AIOStreams is managed by AtlasMedia Server. Change it in Home Assistant under AtlasMedia Server settings. Stream rules still apply on this device.</p>' : ''}
    <div ${c.serverSource ? 'hidden' : ''}>
    <p class="muted small">AtlasMedia has no sources of its own. It plays what your AIOStreams instance finds, and applies your stream rules to every result. Any AIOStreams instance works: a public one, for example ElfHosted's, or your own.</p>
    <label class="small muted" for="aio-instance">AIOStreams instance address</label>
    <input id="aio-instance" class="ta" type="url" spellcheck="false" autocapitalize="none" placeholder="for example https://aiostreams.elfhosted.com" value="">
    <div class="set aio-card">
      ${APP ? `<button class="r setting-action" id="aio-setup"><span class="grow"><b>${hasSources ? 'Change AIOStreams setup' : 'Set up AIOStreams here'}</b><small>Opens that instance's setup page in the player. Add your debrid service and the stream add-ons you want, then press Install at the end: AtlasMedia saves the link by itself.</small></span>${ICON.chev}</button>` : ''}
      <div class="r"><span class="grow"><b>${APP ? 'Or set it up on a phone or computer' : 'Set it up on its own page'}</b><small>Open that instance's page (a QR code appears once you enter its address), set it up and install, then paste the install link below (stremio:// links work too). Typing is easier from a phone: see Settings › General.</small></span>
        <span id="aio-qr" class="aio-qr" aria-hidden="true"></span></div>
    </div>
    <label class="small muted" for="src">AIOStreams install link</label>
    <input id="src" class="ta" type="url" spellcheck="false" autocapitalize="none" placeholder="https://…/manifest.json" value="${esc((c.streamProviders || [])[0] || '')}">
    <div class="row-actions">${APP ? '' : '<button class="btn grey" id="aio-open">Open setup page</button>'}<button class="btn grey" id="test">Test source</button><button class="btn white" id="save">Save source</button>${hasSources ? '<button class="btn grey" id="clear-src">Remove source</button>' : ''}</div>
    <div id="stream-output" role="status"></div></div>
    <div class="section-title">MetaData TMDB</div>
    <p class="muted small">Add a TMDB API key to use TMDB charts, regional streaming catalogs and localized title details.</p>
    <label class="small muted" for="tmdb-key">TMDB API key or read access token</label>
    <input class="ta" id="tmdb-key" type="password" autocomplete="off" placeholder="${c.hasTmdbKey ? 'Key saved' : 'Enter a key'}">
    <label class="small muted" for="catalog-region">Streaming catalog country code</label>
    <input class="ta" id="catalog-region" type="text" maxlength="2" value="${esc(c.catalogRegion)}" autocapitalize="characters">
    <label class="small muted" for="catalog-language">Metadata language</label>
    <select class="ta" id="catalog-language">
      <option value="en-US" ${c.catalogLanguage === 'en-US' ? 'selected' : ''}>English</option>
      <option value="el-GR" ${c.catalogLanguage === 'el-GR' ? 'selected' : ''}>Ελληνικά</option>
    </select>
    <div class="row-actions"><button class="btn grey" id="test-tmdb">Test key</button><button class="btn white" id="save-tmdb">Save catalog settings</button>${c.hasTmdbKey ? '<button class="btn grey" id="clear-tmdb">Remove key</button>' : ''}</div>
    <p class="muted small"><img src="/tmdb-logo.svg" alt="TMDB" width="16" height="16" style="vertical-align:middle;margin-right:6px">This product uses the TMDB API but is not endorsed or certified by TMDB. Streaming availability provided by JustWatch.</p>
    `}</div>`;
  if (setup) bindAudioLanguage(c);
  if ($('#aio-setup-first')) $('#aio-setup-first').onclick = () => { location.hash = '#/sources'; };
  const busy = (b, t) => { b.disabled = true; b.textContent = t; };
  bindServerBlock($('#server-box'));
  if (setup) return;
  const streamOutput = $('#stream-output');
  const sourceLinks = () => [$('#src').value.trim()].filter(Boolean);
  // The instance: from the saved install link when there is one, otherwise the example, editable either way.
  const saved = (c.streamProviders || [])[0];
  const instance = $('#aio-instance');
  instance.value = saved ? (() => { try { return new URL(saved).origin + '/'; } catch { return ''; } })() : '';
  const instanceUrl = () => { const v = instance.value.trim(); return v ? (/^https?:\/\//i.test(v) ? v : `https://${v}`) : ''; };
  // The QR code follows the address typed; there is no default instance.
  const drawQr = () => {
    const q = $('#aio-qr'); if (!q) return;
    if (!/^https:\/\/[^\s/]+/i.test(instanceUrl())) { q.innerHTML = ''; return; }
    api(`/api/sources/aiostreams?url=${encodeURIComponent(instanceUrl())}`)
      .then((r) => { if (r.qr) q.innerHTML = `<img src="${esc(r.qr)}" width="120" height="120" alt="">`; }).catch(() => {});
  };
  drawQr(); instance.onchange = drawQr;
  const needInstance = () => { if (!/^https:\/\/[^\s/]+/i.test(instanceUrl())) { toast('Enter the https address of an AIOStreams instance.'); instance.focus(); return null; } return instanceUrl(); };
  if ($('#aio-setup')) $('#aio-setup').onclick = () => { const u = needInstance(); if (u) window.Android.setupAioStreams(u); };
  if ($('#aio-open')) $('#aio-open').onclick = () => { const u = needInstance(); if (u) window.open(u, '_blank', 'noopener'); };
  if ($('#clear-src')) $('#clear-src').onclick = async () => {
    try { await api('/api/config', { streamProviders: [] }); LIB = null; toast('Source removed'); render(); } catch (e) { toast(e.message); }
  };
  $('#save').onclick = async () => {
    try { await api('/api/config', { streamProviders: sourceLinks() }); LIB = null; toast('Source saved'); render(); } catch (e) { toast(e.message); }
  };
  $('#test').onclick = async () => {
    streamOutput.textContent = 'Testing source…';
    try {
      const result = await api('/api/plugins/streams/test', { urls: sourceLinks() });
      streamOutput.innerHTML = result.results.map((item) => `<div class="smart" style="border:0">${item.ok ? ICON.ok : ICON.err}<div><b>${esc(item.name)}</b><div class="muted small">${esc(item.detail)}</div></div></div>`).join('') || '<p class="muted">Enter your AIOStreams link first.</p>';
    } catch (e) { streamOutput.textContent = e.message; }
  };
  $('#test-tmdb').onclick = async () => {
    const button = $('#test-tmdb');
    busy(button, 'Testing…');
    try { await api('/api/plugins/metadata/test', { key: $('#tmdb-key').value.trim() || null }); toast('TMDB key accepted'); } catch (e) { toast(e.message); }
    button.disabled = false;
    button.textContent = 'Test key';
  };
  $('#save-tmdb').onclick = async () => {
    const region = $('#catalog-region').value.trim().toUpperCase();
    if (!/^[A-Z]{2}$/.test(region)) { toast('Enter a two-letter country code.'); return; }
    const key = $('#tmdb-key').value.trim();
    const settings = { catalogRegion: region, catalogLanguage: $('#catalog-language').value };
    if (key) settings.tmdbKey = key;
    try { await api('/api/config', settings); toast('Catalog settings saved'); render(); } catch (e) { toast(e.message); }
  };
  if ($('#clear-tmdb')) $('#clear-tmdb').onclick = async () => {
    try { await api('/api/config', { tmdbKey: null }); toast('TMDB key removed'); render(); } catch (e) { toast(e.message); }
  };

});

// Android back button + app resume hooks
window.appBack = () => {
  if (navigation.close()) return true;
  if (!$('#sheet').hidden) { closeSheet(); return true; }
  const h = location.hash;
  // As the home screen, Back at the root stays on AtlasMedia's home page instead of leaving the launcher (can be turned off in Settings).
  if (!h || h === '#/home') return !!(APP && LIB.settings.homeBackStays !== false && window.Android.isHomeApp && window.Android.isHomeApp());
  if (h.startsWith('#/title/')) backFromDetails(); else history.back();
  return true;
};
/** Home key / HOME intent: close overlays and return to the launcher's home page (can be turned off in Settings). */
window.launcherHome = () => {
  if (LIB.settings.homeReturnHome === false) return;
  lockApps();
  closeSheet();
  navigation.close(null);
  const h = location.hash;
  if (!h || h === '#/home' || h === '#/') { render(); window.scrollTo(0, 0); }
  else location.hash = '#/home';
};
window.appResume = () => {
  void explore.refresh();
  if (location.hash.startsWith('#/title/')) void syncTitle();
  else if (/^#\/(downloads|settings|sources|remote-buttons)$/.test(location.hash)) render();
};
// Replicated settings from a Config Master arrived: apply interface/glass values and refresh open settings pages.
window.settingsChanged = async () => {
  try { await loadLibrary(); } catch (_) { /* keep the current view */ }
  void explore.refresh();
  if (location.hash === '#/settings') drawSettings();
  else if (location.hash === '#/remote-buttons') drawRemoteButtons();
};

// ---------------------------------------------------------------- boot
if (APP) document.body.classList.add('app');
// Apply the interface language and zoom from Settings before the first page is drawn.
loadLibrary().catch(() => {}).finally(render);

if (APP && window.Android.isTelevision?.()) { document.body.classList.add('tv'); applyGlass(); }

// ---------------------------------------------------------------- In-app updates
function updateSheet(u) {
  sheet(`<h3>AtlasMedia Player ${esc(u.latest)} is available</h3><p class="sheet-copy muted">You have ${esc(u.current)}.${u.notes ? ` ${esc(u.notes)}` : ''}</p>
    <button class="opt" id="update-install">${ICON.down}<span>Download and install</span></button>`);
  $('#update-install').onclick = (event) => installUpdate(event.currentTarget);
}

async function installUpdate(button) {
  const label = button.querySelector('span');
  button.disabled = true;
  try { await api('/api/update/install', {}); } catch (e) { button.disabled = false; toast(e.message); return; }
  const poll = setInterval(async () => {
    const u = await api('/api/update').catch(() => null);
    if (!u || !document.body.contains(button)) { if (!u) return; clearInterval(poll); return; }
    if (u.state === 'downloading') { label.textContent = `Downloading… ${u.progress}%`; return; }
    clearInterval(poll);
    button.disabled = false;
    if (u.state === 'permission') label.textContent = 'Allow “Install unknown apps” for AtlasMedia Player, come back and press again';
    else if (u.state === 'installing') label.textContent = 'Confirm the installation on screen';
    else if (u.state === 'error') { label.textContent = 'Try again'; toast(u.error || 'Update failed'); }
    if (u.error && u.state !== 'error') toast(u.error);
  }, 1000);
}

if (APP) setTimeout(async () => {
  try {
    const u = await api('/api/update');
    if (u.auto && u.available && u.state === "permission" && sessionStorage.getItem('update-offered') !== u.latest) {
      sessionStorage.setItem('update-offered', u.latest);
      if (actionSheet.hidden) updateSheet(u);
    }
  } catch { /* offline: try next time */ }
}, 5000);

// ---------------------------------------------------------------- Direct play
function playDirect(type, id, local) {
  if (!APP || !id) return false;
  if (local) { showTitleBehindPlayer(type, id); window.Android.play(id); return true; }
  playOnline(type, id);
  return true;
}

// Every title card opens the same title sheet. Holding OK, a long press or the Menu key opens the full title
// page; the remote's Play button plays straight away.
const cardFrom = (el) => { const card = el?.closest?.('[data-card]'); return card && CARD.has(card.dataset.card) ? card : null; };
document.addEventListener('click', (event) => {
  const card = cardFrom(event.target);
  if (!card || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey || event.button !== 0) return;
  event.preventDefault();
  card.focus({ preventScroll: true });
  titleSheet(CARD.get(card.dataset.card));
}, true);

document.addEventListener('contextmenu', (event) => {
  const card = cardFrom(event.target);
  if (!card) return;
  event.preventDefault();
  openTitlePage(CARD.get(card.dataset.card));
});

let cardHold = null;
document.addEventListener('keydown', (event) => {
  if (!actionSheet.hidden || event.altKey || event.ctrlKey || event.metaKey) return;
  const card = cardFrom(document.activeElement);
  if (!card) return;
  const m = CARD.get(card.dataset.card);
  if (event.key === 'Enter') {
    event.preventDefault();
    if (!event.repeat && !cardHold) cardHold = { card, held: false, timer: setTimeout(() => { if (cardHold) { cardHold.held = true; openTitlePage(m); } }, 600) };
    return;
  }
  if (event.key === 'ContextMenu') { event.preventDefault(); openTitlePage(m); return; }
  if (['MediaPlayPause', 'MediaPlay'].includes(event.key)) { event.preventDefault(); quickPlay(m); }
});
document.addEventListener('keyup', (event) => {
  if (event.key !== 'Enter' || !cardHold) return;
  const { card, held, timer } = cardHold;
  clearTimeout(timer);
  cardHold = null;
  event.preventDefault();
  if (!held && card.isConnected) titleSheet(CARD.get(card.dataset.card));
});

// ---- Set up from phone or computer (RemoteSetup.kt) ----
let remoteTimer = 0;
const fmtRemoteCode = (c) => (c ? `${c.slice(0, 3)} ${c.slice(3)}` : '');
async function drawRemoteSetup() {
  const box = $('#remote-setup');
  if (!box) return;
  clearTimeout(remoteTimer);
  const set = box.querySelector('.set');
  const row = (html) => `<div class="r">${html}</div>`;
  const focusId = document.activeElement && box.contains(document.activeElement) ? document.activeElement.id : '';
  let s;
  try { s = await api('/api/remote'); } catch (e) { set.innerHTML = row(`<span class="grow"><small>${esc(e.message)}</small></span>`); return; }
  if (!box.isConnected) return;
  const ago = (ms) => {
    const m = Math.round((Date.now() - ms) / 60000);
    return m < 1 ? 'just now' : m < 60 ? `${m} min ago` : m < 1440 ? `${Math.round(m / 60)} h ago` : `${Math.round(m / 1440)} days ago`;
  };
  if (s.remote) {
    set.innerHTML = row(`<span class="grow"><b>Connected to ${esc(s.deviceName)}</b><small>You are changing this device's settings from your browser. Changes apply straight away.</small></span>`)
      + `<button class="r setting-action" id="remote-logout"><span class="grow"><b>Sign out this browser</b><small>You will need the code shown on the TV to connect again.</small></span>${ICON.chev}</button>`;
    $('#remote-logout').onclick = async () => {
      await fetch('/remote/logout', { method: 'POST', headers: { 'X-Nemesis': '1' } }).catch(() => {});
      location.replace('/remote/pair');
    };
    return;
  }
  const toggle = `<button class="r setting-action" id="remote-toggle" aria-pressed="${s.enabled}"><span class="grow"><b>Allow setup from phone or computer</b><small>Only browsers on your home network that scan the QR code or enter the code.</small></span><span class="switch ${s.enabled ? 'on' : ''}"></span></button>`;
  const list = s.sessions.map((d) => `<div class="r"><span class="grow"><b>${esc(d.name)}</b><small>Last used ${ago(d.lastSeen)}</small></span><button class="btn grey" id="remote-revoke-${esc(d.id)}" data-remote-revoke="${esc(d.id)}">Sign out</button></div>`).join('');
  if (!s.enabled) set.innerHTML = toggle;
  else if (!s.url) set.innerHTML = row('<span class="grow"><b>Not connected to a network</b><small>Connect this device to Wi-Fi or Ethernet to set it up from a phone or computer.</small></span>') + toggle;
  else set.innerHTML = `<div class="r remote-pair"><img id="remote-qr" class="remote-qr" src="${esc(s.qr || '')}" width="190" height="190" alt="QR code for setup from a phone">
      <span class="grow"><b>Scan with your phone's camera</b><small>Or on a computer, open</small><span class="remote-url">${esc(s.url)}</span><small>and enter this code:</small><span class="remote-code" id="remote-code">${esc(fmtRemoteCode(s.code))}</span><small id="remote-expiry"></small></span></div>
    <button class="r setting-action" id="remote-new-code"><span class="grow"><b>New code</b><small>The code also changes after each use and every 10 minutes.</small></span>${ICON.refresh}</button>
    ${list ? `<div class="r"><span class="grow"><b>Signed-in browsers</b><small>They can change this device's settings until you sign them out.</small></span><button class="btn grey" id="remote-revoke-all" data-remote-revoke="all">Sign out all</button></div>${list}` : ''}
    ${toggle}`;
  if (focusId) $(`#${focusId}`)?.focus({ preventScroll: true });
  $('#remote-toggle').onclick = async () => {
    try { await api('/api/remote/enabled', { enabled: !s.enabled }); } catch (e) { toast(e.message); }
    await drawRemoteSetup();
    $('#remote-toggle')?.focus({ preventScroll: true });
  };
  set.querySelectorAll('[data-remote-revoke]').forEach((b) => {
    b.onclick = async () => {
      try { await api('/api/remote/revoke', { id: b.dataset.remoteRevoke }); toast('Signed out'); } catch (e) { toast(e.message); }
      await drawRemoteSetup();
      ($('#remote-new-code') || $('#remote-toggle'))?.focus({ preventScroll: true });
    };
  });
  const showCode = (n) => {
    const qr = $('#remote-qr'); const code = $('#remote-code'); const ex = $('#remote-expiry');
    if (qr && n.qr && n.code !== s.code) qr.src = n.qr;
    if (code) code.textContent = fmtRemoteCode(n.code);
    if (ex && n.expiresIn != null) ex.textContent = `Changes in ${Math.max(1, Math.ceil(n.expiresIn / 60))} min`;
    s = { ...s, code: n.code, qr: n.qr };
  };
  if ($('#remote-new-code')) $('#remote-new-code').onclick = async () => {
    try { showCode(await api('/api/remote/code', {})); } catch (e) { toast(e.message); }
  };
  showCode(s);
  // Keep the QR code and code current without redrawing, so the remote's focus stays where it is.
  const tick = async () => {
    if (!box.isConnected) return;
    try {
      const n = await api('/api/remote');
      if (n.enabled !== s.enabled || n.sessions.length !== s.sessions.length || !!n.url !== !!s.url) { drawRemoteSetup(); return; }
      showCode(n);
    } catch (_) { /* try again on the next tick */ }
    remoteTimer = setTimeout(tick, 4000);
  };
  if (s.enabled && s.url) remoteTimer = setTimeout(tick, 4000);
}

// ---- Settings › Stream rules (StreamRules.kt) ----
let RULES_OPTS = null;
async function drawStreamRules(focusId) {
  const root = $('#rules-root');
  if (!root) return;
  let cfg;
  try {
    if (!RULES_OPTS) RULES_OPTS = await api('/api/rules/options');
    cfg = await api('/api/config');
  } catch (e) { root.innerHTML = `<p class="muted">${esc(e.message)}</p>`; return; }
  if (!root.isConnected) return;
  const R = { ...RULES_OPTS.streamDefaults, ...(cfg.streamRules || {}) };
  const C = { ...RULES_OPTS.contentDefaults, ...(cfg.contentRules || {}) };
  const countryName = Object.fromEntries(RULES_OPTS.countries.map((c) => [c.code, c.name]));
  const langName = { per: 'Persian', may: 'Malay', tib: 'Tibetan', bur: 'Burmese', tgl: 'Tagalog', chi: 'Chinese', arm: 'Armenian', geo: 'Georgian', ...Object.fromEntries(RULES_OPTS.languages.map((l) => [l.code, l.name])), ...(RULES_OPTS.audioOptions || {}) };
  const sizes = [[0, 'No limit'], ...[0.5, 1, 2, 3, 5, 8, 10, 15, 20, 30, 50, 80].map((g) => [g, `${g} GB`])];
  const resOpts = (anyLabel) => [['any', anyLabel], ['2160p', '4K (2160p)'], ['1440p', '1440p'], ['1080p', '1080p'], ['720p', '720p'], ['480p', 'SD (480p)']];

  const section = (title, rows) => `<section class="settings-section"><h2 class="section-title">${title}</h2><div class="set">${rows.join('')}</div></section>`;
  const note = (html) => `<div class="r"><span class="grow"><small>${html}</small></span></div>`;
  const toggle = (scope, k, title, desc) => {
    const on = !!(scope === 'C' ? C : R)[k];
    return `<button class="r setting-action" id="rule-${k}" data-rule-bool="${scope}:${k}" aria-pressed="${on}"><span class="grow"><b>${title}</b>${desc ? `<small>${desc}</small>` : ''}</span><span class="switch ${on ? 'on' : ''}"></span></button>`;
  };
  const choice = (k, title, desc, options, numeric = false) => `<label class="r setting-select"><span class="grow"><b>${title}</b>${desc ? `<small>${desc}</small>` : ''}</span>
    <select id="rule-${k}" data-rule-sel="${k}"${numeric ? ' data-num="1"' : ''} aria-label="${esc(title)}">${options.map(([v, label]) => `<option value="${esc(String(v))}"${String(v) === String(R[k]) ? ' selected' : ''}>${esc(label)}</option>`).join('')}</select></label>`;
  // An editable list: each entry is a button that removes it (the first can be moved with ↑ in ordered lists).
  const list = (scope, k, title, desc, { nameOf = (v) => v, pick = null, placeholder = '', ordered = false } = {}) => {
    const items = (scope === 'C' ? C : R)[k] || [];
    const chips = items.length ? items.map((v, i) => `<span class="rule-chip">${ordered && i > 0 ? `<button class="chip-move" id="up-${k}-${i}" data-chip-up="${scope}:${k}:${i}" aria-label="Move ${esc(nameOf(v))} up">↑</button>` : ''}<button class="chip" id="chip-${k}-${i}" data-chip="${scope}:${k}:${i}" aria-label="Remove ${esc(nameOf(v))}">${ordered ? `${i + 1}. ` : ''}${esc(nameOf(v))}<span aria-hidden="true"> ×</span></button></span>`).join('')
      : '<span class="muted small">None</span>';
    const adder = pick
      ? `<select id="add-${k}" aria-label="Add to ${esc(title)}"><option value="">Add…</option>${pick.filter(([v]) => !items.includes(v)).map(([v, label]) => `<option value="${esc(v)}">${esc(label)}</option>`).join('')}</select>`
      : `<input id="add-${k}" type="text" autocomplete="off" placeholder="${esc(placeholder)}" aria-label="Add to ${esc(title)}">`;
    return `<div class="r rule-list"><span class="grow"><b>${title}</b>${desc ? `<small>${desc}</small>` : ''}<span class="rule-chips">${chips}</span>
      <span class="rule-add">${adder}<button class="btn grey" id="add-${k}-btn" data-add="${scope}:${k}">Add</button></span></span></div>`;
  };
  const active = ['cachedOnly', 'excludeCam', 'excludeTv', 'excludeDvd', 'excludeRemux', 'exclude3d', 'excludeDv', 'excludeHdr', 'excludeHevc', 'excludeAv1'].filter((k) => R[k]).length
    + (R.minRes !== 'any') + (R.maxRes !== 'any') + ['movieMinGb', 'movieMaxGb', 'episodeMinGb', 'episodeMaxGb'].filter((k) => R[k] > 0).length
    + (R.audioStrict && R.audioLanguages.length ? 1 : 0) + R.blockedGroups.length + R.excludedKeywords.length + (R.requiredKeywords.length ? 1 : 0);

  root.innerHTML = [
    section(t('RULES_NAV'), [
      note(`<b>${active} active ${active === 1 ? 'rule' : 'rules'}.</b> They apply to every stream list on this device, online playback and downloads, including the results of your AIOStreams link. Typing is easier from a phone or computer: see Settings › General.`),
      note('All sources are debrid links, so seeders, peers and torrent age are not used. What matters is whether a file is already cached (instant).'),
      `<button class="r setting-action" id="rules-reset"><span class="grow"><b>Reset stream rules</b><small>Back to the defaults: leave out cinema recordings and 3D only.</small></span>${ICON.refresh}</button>`,
    ]),
    section(t('RULES_LEAVE_OUT'), [
      toggle('R', 'cachedOnly', 'Only instantly available streams', 'Leave out links your debrid service still has to download (no ⚡ or [AD+] mark).'),
      toggle('R', 'excludeCam', 'Cinema recordings', 'CAM, TS, TC and screeners.'),
      toggle('R', 'excludeTv', 'TV captures', 'HDTV, DVB and satellite recordings.'),
      toggle('R', 'excludeDvd', 'DVD rips', 'Low resolution.'),
      toggle('R', 'excludeRemux', 'REMUX', 'Untouched disc copies: the best picture, but often 30–80 GB.'),
      toggle('R', 'exclude3d', '3D versions', 'Side-by-side and over-under files.'),
      toggle('R', 'excludeDv', 'Dolby Vision', 'Use when Dolby Vision files show wrong colours on this TV.'),
      toggle('R', 'excludeHdr', 'HDR', 'HDR10 and HDR10+. Use on screens without HDR.'),
      toggle('R', 'excludeHevc', 'HEVC (x265)', 'Usually not needed: Prefer compatible files already checks what this device decodes.'),
      toggle('R', 'excludeAv1', 'AV1', 'Older TV boxes cannot decode AV1 in hardware.'),
    ]),
    section(t('RULES_RES_SIZE'), [
      choice('minRes', 'Lowest resolution', 'Streams below this are left out.', resOpts('Any')),
      choice('maxRes', 'Highest resolution', 'Streams above this are left out.', resOpts('Any')),
      choice('movieMinGb', 'Films: smallest file', 'Very small files are often poor quality.', sizes, true),
      choice('movieMaxGb', 'Films: largest file', 'Large files take longer to start and to download.', sizes, true),
      choice('episodeMinGb', 'Episodes: smallest file', '', sizes, true),
      choice('episodeMaxGb', 'Episodes: largest file', '', sizes, true),
      note('Streams that do not state their size or resolution are kept.'),
    ]),
    section(t('RULES_AUDIO'), [
      list('R', 'audioLanguages', 'Audio languages, in order', R.audioLanguages.length ? 'The first language is preferred; the others are next best.' : `Empty: the Audio language setting is used (${esc(langName[cfg.audioLanguage] || cfg.audioLanguage)} first).`,
        { nameOf: (v) => langName[v] || v, pick: Object.entries(RULES_OPTS.audioOptions || {}).map(([code, name]) => [code, name]), ordered: true }),
      toggle('R', 'audioStrict', 'Only these languages', 'Leave out streams whose audio is known and is none of the languages above. Unlabeled streams are kept.'),
      toggle('R', 'preferSurround', 'Prefer surround sound', '5.1/7.1, Dolby Digital Plus, Atmos, DTS and TrueHD move up.'),
    ]),
    section(t('RULES_GROUPS'), [
      note('The release group is the name at the end of a file, for example …x264-<b>FLUX</b>. AtlasMedia already uses it to match subtitles. Blocked groups never appear; preferred groups move up when everything else is equal.'),
      list('R', 'preferredGroups', 'Preferred groups', 'Groups whose files you trust.', { placeholder: 'e.g. FLUX, NTb' }),
      list('R', 'blockedGroups', 'Blocked groups', 'Groups known for fake files, bad encodes or burned-in subtitles.', { placeholder: 'e.g. YIFY' }),
    ]),
    section(t('RULES_KEYWORDS'), [
      list('R', 'excludedKeywords', 'Leave out streams containing', 'Whole words in the file name, for example HC (burned-in subtitles), KORSUB, SAMPLE. Write /…/ for a pattern.', { placeholder: 'e.g. HC, KORSUB' }),
      list('R', 'requiredKeywords', 'Only streams containing one of', 'Leave empty to allow all. Example: NF, AMZN to keep only streaming-service releases.', { placeholder: 'e.g. NF, AMZN' }),
    ]),
    section(t('RULES_RANKING'), [
      choice('emphasis', 'What matters most', 'How the remaining streams are ordered.', [['balanced', 'Balanced (recommended)'], ['quality', 'Best picture quality'], ['fast', 'Fastest start (smaller files)'], ['subtitles', 'Best subtitle match']]),
      choice('maxResults', 'Streams to show', '', [[10, '10'], [20, '20'], [40, '40']], true),
      choice('perResolution', 'Per resolution, at most', 'Keeps the list varied, for example 3 × 4K, 3 × 1080p…', [[0, 'No limit'], [2, '2'], [3, '3'], [5, '5'], [10, '10']], true),
      choice('whenNoneMatch', 'When no stream passes the limits', 'Resolution, size, required words and audio. Exclusions, blocked groups and left-out words are always enforced, also on AIOStreams results.', [['relax', 'Show all streams, marked'], ['hide', 'Show none']]),
    ]),
    section(t('RULES_CONTENT'), [
      note('Which titles Discover and recommendations leave out. Adult titles are always left out. This does not affect search or titles you open yourself.'),
      toggle('C', 'hideAnime', 'Leave out anime', ''),
      list('C', 'countries', 'Leave out titles produced in', `${C.countries.length} ${C.countries.length === 1 ? 'country' : 'countries'}.`, { nameOf: (v) => countryName[v] || v, pick: RULES_OPTS.countries.map((c) => [c.code, c.name]) }),
      list('C', 'languages', 'Leave out titles originally in', `${C.languages.length} ${C.languages.length === 1 ? 'language' : 'languages'}.`, { nameOf: (v) => langName[v] || v, pick: RULES_OPTS.languages.map((l) => [l.code, l.name]) }),
      `<button class="r setting-action" id="content-reset"><span class="grow"><b>Restore the built-in lists</b><small>The countries and languages AtlasMedia left out before these settings existed.</small></span>${ICON.refresh}</button>`,
    ]),
  ].join('');

  const save = async (patch, focus) => {
    try { await api('/api/config', patch); } catch (e) { toast(e.message); }
    await drawStreamRules(focus);
  };
  const target = (spec) => { const [scope, k] = spec.split(':'); return [scope === 'C' ? C : R, k, scope]; };
  const patchFor = (scope) => (scope === 'C' ? { contentRules: C } : { streamRules: R });
  root.querySelectorAll('[data-rule-bool]').forEach((b) => {
    b.onclick = () => { const [obj, k, scope] = target(b.dataset.ruleBool); obj[k] = !obj[k]; save(patchFor(scope), b.id); };
  });
  root.querySelectorAll('[data-rule-sel]').forEach((s) => {
    s.onchange = () => { R[s.dataset.ruleSel] = s.dataset.num ? Number(s.value) : s.value; save({ streamRules: R }, s.id); };
  });
  root.querySelectorAll('[data-chip]').forEach((b) => {
    b.onclick = () => {
      const [scope, k, i] = b.dataset.chip.split(':'); const obj = scope === 'C' ? C : R;
      const removed = obj[k][+i]; obj[k] = obj[k].filter((_, n) => n !== +i);
      toast(`Removed ${removed}`);
      save(patchFor(scope), obj[k].length ? `chip-${k}-${Math.min(+i, obj[k].length - 1)}` : `add-${k}`);
    };
  });
  root.querySelectorAll('[data-chip-up]').forEach((b) => {
    b.onclick = () => {
      const [scope, k, i] = b.dataset.chipUp.split(':'); const obj = scope === 'C' ? C : R; const a = [...obj[k]];
      [a[+i - 1], a[+i]] = [a[+i], a[+i - 1]]; obj[k] = a;
      save(patchFor(scope), +i - 1 > 0 ? `up-${k}-${+i - 1}` : `chip-${k}-0`);
    };
  });
  root.querySelectorAll('[data-add]').forEach((b) => {
    const [obj, k, scope] = target(b.dataset.add);
    const input = $(`#add-${k}`);
    const add = () => {
      const values = input.tagName === 'SELECT' ? [input.value] : input.value.split(',').map((v) => v.trim());
      const fresh = values.filter((v) => v && !(obj[k] || []).some((x) => x.toLowerCase() === v.toLowerCase()));
      if (!fresh.length) { input.focus(); return; }
      obj[k] = [...(obj[k] || []), ...fresh];
      save(patchFor(scope), `add-${k}`);
    };
    b.onclick = add;
    if (input.tagName === 'INPUT') input.onkeydown = (e) => { if (e.key === 'Enter') { e.preventDefault(); add(); } };
  });
  $('#rules-reset').onclick = () => save({ streamRules: RULES_OPTS.streamDefaults }, 'rules-reset');
  $('#content-reset').onclick = () => save({ contentRules: RULES_OPTS.contentDefaults }, 'content-reset');
  if (focusId) document.getElementById(focusId)?.focus({ preventScroll: true });
}
function streamRulesNote(rules) {
  if (rules?.relaxed) return '<p class="muted small rule-warn">No stream passed your stream rules, so every stream found is listed. The rule each one breaks is shown.</p>';
  if (rules?.filtered) return `<p class="muted small">${rules.filtered} ${rules.filtered === 1 ? 'stream was' : 'streams were'} left out by your stream rules.</p>`;
  return '';
}

// ---------------------------------------------------------------- Local files & libraries
// Folders on the device, USB drives / SD cards and SMB network shares. Scanned files are matched to titles, and play
// through the local server in any of the built-in players, with online subtitles and watch progress.
let LOCAL = null;
const LOCAL_KINDS = () => [['mixed', t('LOCAL_KIND_MIXED')], ['movies', t('LOCAL_KIND_MOVIES')], ['series', t('LOCAL_KIND_SERIES')]];
const b64url = (s) => btoa(unescape(encodeURIComponent(s))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');

async function playLocalFile(lib, rel, kind) {
  if (!APP) { toast(t('LOCAL_ONLY_IN_APP')); return; }
  try {
    const r = await api('/api/local/play', { lib, rel });
    closeSheet();
    showTitleBehindPlayer(kind || r.type, r.id); // files without a match have no title page and stay here
    window.Android.playOnline(r.id, r.cid);
  } catch (e) { toast(e.message); }
}

function localProgress(it) {
  if (!it.dur || !it.pos) return 0;
  return Math.min(100, Math.round((it.pos / it.dur) * 100));
}

route(/^\/local$/, async () => {
  window.titleSource = 'local';
  $('#app').innerHTML = `${pageHeader(t('LOCAL_TITLE'), { brand: true })}<div class="page"><p class="muted">${esc(t('LOADING'))}</p></div>`;
  await drawLocal();
  pollTimer = setInterval(async () => {
    if (location.hash === '#/local' && LOCAL?.scanning && !$('#app').inert) await drawLocal();
  }, 3000);
});

async function drawLocal() {
  LOCAL = await api('/api/local');
  if (location.hash !== '#/local') return;
  const { libraries, titles, unmatched } = LOCAL;
  const actions = `<button class="header-action" id="local-add" aria-label="${esc(t('LOCAL_ADD'))}" title="${esc(t('LOCAL_ADD'))}">${ICON.plus}<span>${esc(t('LOCAL_ADD'))}</span></button>`
    + (libraries.length ? `<button class="header-action icon-only" id="local-scan" aria-label="${esc(t('LOCAL_SCAN_ALL'))}" title="${esc(t('LOCAL_SCAN_ALL'))}">${ICON.refresh}</button>` : '');
  let html = `${pageHeader(t('LOCAL_TITLE'), { brand: true, action: actions })}<div class="page">`;
  if (APP && !LOCAL.allFiles && libraries.some((l) => l.source === 'device')) {
    html += `<button class="smart" style="width:100%;text-align:left;border:0" onclick="window.Android.requestStorage()">${ICON.err}<div style="flex:1"><b>${esc(t('LOCAL_NEED_FILES'))}</b><div class="muted small">${esc(t('LOCAL_NEED_FILES_DESC'))}</div></div>${ICON.chev}</button>`;
  }
  if (!libraries.length) {
    html += `<div class="empty"><div class="big">${ICON.film}</div><h2>${esc(t('LOCAL_EMPTY_TITLE'))}</h2><p class="muted">${esc(t('LOCAL_EMPTY'))}</p>
      <button class="btn blue" style="margin:20px auto 0;max-width:320px" id="local-add-empty">${ICON.plus}<span>${esc(t('LOCAL_ADD'))}</span></button></div></div>`;
    $('#app').innerHTML = html;
    $('#local-add').onclick = $('#local-add-empty').onclick = () => { location.hash = '#/local/edit'; };
    return;
  }
  html += `<div class="chips local-libs" style="display:flex;flex-wrap:wrap;gap:10px;margin:6px 0 14px">${libraries.map((l) =>
    `<button class="chip" data-lib="${esc(l.id)}">${esc(l.name)}<span>${l.scanning ? esc(l.scanning) : t('LOCAL_N_VIDEOS', { n: l.count })}</span></button>`).join('')}</div>`;
  const continuing = titles.flatMap((ti) => ti.items.filter((it) => { const p = localProgress(it); return p > 2 && p < 95; }).map((it) => ({ ti, it })));
  const card = (ti, i) => {
    const sub = ti.type === 'series' ? t('LOCAL_N_EPISODES', { n: ti.items.length }) : [ti.year, fmt(ti.size)].filter(Boolean).join(' · ');
    const p = ti.type === 'movie' ? localProgress(ti.items[0]) : 0;
    return `<div class="tile"><a class="poster" href="#/local" data-lt="${i}" aria-label="${esc(ti.name)}">${ti.poster ? `<img src="${esc(ti.poster)}" alt="" loading="lazy" onerror="this.remove()">` : ''}<div class="ph">${esc(ti.name)}</div>${p ? `<div class="prog" style="position:absolute;left:0;right:0;bottom:0;height:3px;background:#555"><i style="display:block;height:100%;width:${p}%;background:var(--accent)"></i></div>` : ''}</a>
      <div class="tile-cap"><div class="lc-t">${esc(ti.name)}</div><div class="lc-s">${esc(sub)}</div></div></div>`;
  };
  if (continuing.length) {
    html += `<section class="rowline"><h2>${esc(t('CONTINUE_WATCHING'))}</h2><div class="scroller">${continuing.slice(0, 20).map(({ ti, it }) =>
      `<a class="poster cont" href="#/local" data-play-lib="${esc(it.lib)}" data-play-rel="${esc(it.rel)}" aria-label="${esc(ti.name)}">${ti.poster ? `<img src="${esc(ti.poster)}" alt="" loading="lazy" onerror="this.remove()">` : `<div class="ph">${esc(ti.name)}</div>`}<div class="cap"><b>${esc(ti.name)}</b><span>${esc(it.season ? code(it.season, it.episode) : '')}</span></div><div class="prog"><i style="width:${localProgress(it)}%"></i></div></a>`).join('')}</div></section>`;
  }
  const movies = titles.map((ti, i) => [ti, i]).filter(([ti]) => ti.type === 'movie');
  const series = titles.map((ti, i) => [ti, i]).filter(([ti]) => ti.type === 'series');
  if (movies.length) html += `<h2 class="section-title">${esc(t('LOCAL_MOVIES'))}</h2><div class="lgrid">${movies.map(([ti, i]) => card(ti, i)).join('')}</div>`;
  if (series.length) html += `<h2 class="section-title">${esc(t('LOCAL_SERIES'))}</h2><div class="lgrid">${series.map(([ti, i]) => card(ti, i)).join('')}</div>`;
  if (unmatched.length) {
    html += `<h2 class="section-title">${esc(t('LOCAL_OTHER'))}</h2><p class="muted small">${esc(t('LOCAL_OTHER_DESC'))}</p><div class="set">${unmatched.slice(0, 300).map((u, i) =>
      `<button class="r setting-action" data-um="${i}"><span class="grow"><b>${esc(u.file)}</b><small>${esc([u.rel.includes('/') ? u.rel.slice(0, u.rel.lastIndexOf('/')) : '', fmt(u.size)].filter(Boolean).join(' · '))}</small></span>${ICON.play}</button>`).join('')}</div>`;
  }
  if (!titles.length && !unmatched.length) {
    html += `<div class="empty"><div class="big">${ICON.film}</div><h2>${esc(LOCAL.scanning ? t('LOCAL_SCANNING') : t('LOCAL_NOTHING_FOUND'))}</h2><p class="muted">${esc(LOCAL.scanning ? t('LOCAL_SCANNING_DESC') : t('LOCAL_NOTHING_FOUND_DESC'))}</p></div>`;
  }
  html += '</div>';
  const restore = navigation.remember($('#app'));
  $('#app').innerHTML = html;
  restore();
  $('#local-add').onclick = () => { location.hash = '#/local/edit'; };
  if ($('#local-scan')) $('#local-scan').onclick = async () => { await api('/api/local/scan', {}).catch((e) => toast(e.message)); toast(t('LOCAL_SCAN_STARTED')); drawLocal(); };
  document.querySelectorAll('[data-lib]').forEach((b) => { b.onclick = () => libraryMenu(libraries.find((l) => l.id === b.dataset.lib)); });
  document.querySelectorAll('[data-lt]').forEach((a) => { a.onclick = (e) => { e.preventDefault(); localTitleSheet(titles[+a.dataset.lt]); }; });
  document.querySelectorAll('[data-play-lib]').forEach((a) => { a.onclick = (e) => { e.preventDefault(); playLocalFile(a.dataset.playLib, a.dataset.playRel); }; });
  document.querySelectorAll('[data-um]').forEach((b) => { b.onclick = () => unmatchedSheet(unmatched[+b.dataset.um]); });
}

function localTitleSheet(ti) {
  const head = `<h3>${esc(ti.name)}</h3><p class="muted small local-sub">${esc([ti.year, typeName(ti.type), fmt(ti.size)].filter(Boolean).join(' · '))}</p>`;
  const rows = ti.items.map((it, i) => {
    const p = localProgress(it);
    const label = it.season ? `${code(it.season, it.episode)}` : (p ? t('LOCAL_RESUME') : t('PLAY'));
    return `<button class="r setting-action" data-pi="${i}"><span class="grow"><b>${esc(label)}${p ? ` · ${t('PCT_WATCHED', { n: p })}` : ''}</b><small>${esc(it.file)} · ${esc(fmt(it.size))}</small></span>${ICON.play}</button>`;
  }).join('');
  sheet(`${head}<div class="set">${rows}
    <a class="r" href="#/title/${esc(ti.type)}/${esc(ti.imdbId)}"><span class="grow"><b>${esc(t('LOCAL_TITLE_PAGE'))}</b><small>${esc(t('LOCAL_TITLE_PAGE_DESC'))}</small></span>${ICON.chev}</a>
    <button class="r setting-action" id="lt-fix"><span class="grow"><b>${esc(t('LOCAL_FIX_MATCH'))}</b><small>${esc(t('LOCAL_FIX_MATCH_DESC'))}</small></span>${ICON.chev}</button></div>`);
  actionSheet.querySelectorAll('[data-pi]').forEach((b) => { b.onclick = () => { const it = ti.items[+b.dataset.pi]; playLocalFile(it.lib, it.rel, ti.type); }; });
  $('#lt-fix').onclick = () => fixMatch(ti.items, ti.type);
}

function unmatchedSheet(u) {
  sheet(`<h3>${esc(u.file)}</h3><p class="muted small local-sub">${esc(u.rel)} · ${esc(fmt(u.size))}</p><div class="set">
    <button class="r setting-action" id="um-play"><span class="grow"><b>${esc(t('PLAY'))}</b></span>${ICON.play}</button>
    <button class="r setting-action" id="um-fix"><span class="grow"><b>${esc(t('LOCAL_FIX_MATCH'))}</b><small>${esc(t('LOCAL_FIX_MATCH_DESC'))}</small></span>${ICON.chev}</button></div>`);
  $('#um-play').onclick = () => playLocalFile(u.lib, u.rel);
  $('#um-fix').onclick = () => fixMatch([u], u.type || 'movie', u.query);
}

/** Searches the catalogue and assigns the chosen title to the files (all episodes of a series at once). */
function fixMatch(items, type, query = '') {
  sheet(`<h3>${esc(t('LOCAL_FIX_MATCH'))}</h3><div class="set"><label class="r setting-select"><span class="grow"><b>${esc(t('NAV_SEARCH'))}</b></span>
    <input id="fix-q" type="search" autocomplete="off" value="${esc(query)}" aria-label="${esc(t('NAV_SEARCH'))}"></label></div><div id="fix-results"></div>
    <button class="btn grey" id="fix-clear">${esc(t('LOCAL_UNMATCH'))}</button>`);
  const input = $('#fix-q');
  const save = async (m) => {
    try {
      for (const it of items) await api('/api/local/rematch', { lib: it.lib, rel: it.rel, imdbId: m?.id || null, name: m?.name, poster: m?.poster, type: m?.type || type });
      closeSheet(); toast(t('LOCAL_MATCH_SAVED')); drawLocal();
    } catch (e) { toast(e.message); }
  };
  const run = async () => {
    const q = input.value.trim();
    if (!q) return;
    $('#fix-results').innerHTML = `<p class="muted">${esc(t('LOADING'))}</p>`;
    const { results } = await api(`/api/search?q=${encodeURIComponent(q)}`).catch(() => ({ results: [] }));
    const box = $('#fix-results');
    if (!box) return;
    box.innerHTML = results.length ? `<div class="set">${results.slice(0, 12).map((m, i) =>
      `<button class="r setting-action" data-fx="${i}"><span class="grow"><b>${esc(m.name)}</b><small>${esc([m.year, typeName(m.type)].filter(Boolean).join(' · '))}</small></span>${ICON.chev}</button>`).join('')}</div>`
      : `<p class="muted">${esc(t('LOCAL_NO_RESULTS'))}</p>`;
    box.querySelectorAll('[data-fx]').forEach((b) => { b.onclick = () => save(results[+b.dataset.fx]); });
  };
  input.onkeydown = (e) => { if (e.key === 'Enter') { e.preventDefault(); run(); } };
  $('#fix-clear').onclick = () => save(null);
  if (query) run(); else input.focus();
}

function libraryMenu(l) {
  const where = l.source === 'smb' ? `\\\\${l.host}\\${l.share}${l.path ? `\\${l.path.replace(/\//g, '\\')}` : ''}` : l.path;
  sheet(`<h3>${esc(l.name)}</h3><p class="muted small local-sub">${esc(where)} · ${esc(LOCAL_KINDS().find(([k]) => k === l.kind)?.[1] || '')}</p><div class="set">
    <a class="r" href="#/local/browse/${esc(l.id)}"><span class="grow"><b>${esc(t('LOCAL_BROWSE'))}</b><small>${esc(t('LOCAL_BROWSE_DESC'))}</small></span>${ICON.chev}</a>
    <button class="r setting-action" id="lib-scan"><span class="grow"><b>${esc(t('LOCAL_SCAN'))}</b><small>${esc(l.scanning || (l.scannedAt ? t('LOCAL_LAST_SCAN', { date: new Date(l.scannedAt).toLocaleString() }) : ''))}</small></span>${ICON.refresh}</button>
    <a class="r" href="#/local/edit/${esc(l.id)}"><span class="grow"><b>${esc(t('LOCAL_EDIT'))}</b></span>${ICON.chev}</a>
    <button class="r setting-action" id="lib-remove"><span class="grow"><b>${esc(t('LOCAL_REMOVE'))}</b><small>${esc(t('LOCAL_REMOVE_DESC'))}</small></span>${ICON.trash}</button></div>`);
  $('#lib-scan').onclick = async () => { await api('/api/local/scan', { id: l.id }).catch((e) => toast(e.message)); closeSheet(); toast(t('LOCAL_SCAN_STARTED')); drawLocal(); };
  $('#lib-remove').onclick = async () => {
    const b = $('#lib-remove');
    if (!b.dataset.confirm) { b.dataset.confirm = '1'; b.querySelector('b').textContent = t('LOCAL_REMOVE_CONFIRM'); return; }
    await api('/api/local/delete', { id: l.id }).catch((e) => toast(e.message));
    closeSheet(); drawLocal();
  };
}

// Folder view of a library: open folders, play any video.
route(/^\/local\/browse\/([0-9a-f]{10})(?:\/(.*))?$/, async (lib, path = '') => {
  window.titleSource = 'local';
  const rel = path && path !== 'undefined' ? path : '';   // the router passes "undefined" for an unmatched group
  const res = await api(`/api/local/browse?lib=${lib}&path=${encodeURIComponent(rel)}`);
  const up = res.parent === null ? '#/local' : `#/local/browse/${lib}${res.parent ? `/${encodeURIComponent(res.parent)}` : ''}`;
  const join = (name) => (rel ? `${rel}/${name}` : name);
  $('#app').innerHTML = `${pageHeader(rel ? rel.split('/').pop() : res.lib.name, { back: up, detail: rel ? `${res.lib.name} / ${rel}` : '' })}<div class="page"><div class="set">
    ${res.folders.map((f) => `<a class="r" href="#/local/browse/${lib}/${encodeURIComponent(join(f))}"><span class="grow"><b>${esc(f)}</b></span>${ICON.chev}</a>`).join('')}
    ${res.videos.map((v, i) => `<button class="r setting-action" data-v="${i}"><span class="grow"><b>${esc(v.name)}</b><small>${esc(fmt(v.size))}</small></span>${ICON.play}</button>`).join('')}
    ${!res.folders.length && !res.videos.length ? `<div class="r"><span class="grow muted">${esc(t('LOCAL_FOLDER_EMPTY'))}</span></div>` : ''}</div></div>`;
  document.querySelectorAll('[data-v]').forEach((b) => { b.onclick = () => playLocalFile(lib, join(res.videos[+b.dataset.v].name)); });
});

// Add or edit a library: name, kind, and a folder on the device / a USB drive, or on a network share.
route(/^\/local\/edit(?:\/([0-9a-f]{10}))?$/, async (id) => {
  window.titleSource = 'local';
  const state = LOCAL || await api('/api/local');
  const old = id && id !== 'undefined' ? state.libraries.find((l) => l.id === id) : null;
  const f = old ? { ...old, password: '' } : { name: '', kind: 'mixed', source: 'device', path: '', host: '', share: '', user: '', password: '', domain: '' };
  const field = (k, label, type = 'text', hint = '') => `<label class="r setting-select"><span class="grow"><b>${esc(label)}</b>${hint ? `<small>${esc(hint)}</small>` : ''}</span>
    <input id="lf-${k}" type="${type}" autocomplete="off" value="${esc(f[k] || '')}" aria-label="${esc(label)}"></label>`;
  const select = (k, label, options) => `<label class="r setting-select"><span class="grow"><b>${esc(label)}</b></span><select id="lf-${k}" aria-label="${esc(label)}">${options.map(([v, l]) => `<option value="${esc(v)}"${f[k] === v ? ' selected' : ''}>${esc(l)}</option>`).join('')}</select></label>`;
  const draw = () => {
    $('#app').innerHTML = `${pageHeader(old ? t('LOCAL_EDIT') : t('LOCAL_ADD'), { back: '#/local' })}<div class="page">
      <div class="set">${field('name', t('LOCAL_NAME'))}${select('kind', t('LOCAL_KIND'), LOCAL_KINDS())}
        ${select('source', t('LOCAL_SOURCE'), [['device', t('LOCAL_SOURCE_DEVICE')], ['smb', t('LOCAL_SOURCE_SMB')]])}</div>
      ${f.source === 'smb' ? `<div class="set">${field('host', t('LOCAL_SMB_HOST'), 'text', t('LOCAL_SMB_HOST_DESC'))}${field('share', t('LOCAL_SMB_SHARE'))}
        ${field('user', t('LOCAL_SMB_USER'), 'text', t('LOCAL_SMB_USER_DESC'))}<label class="r setting-select"><span class="grow"><b>${esc(t('LOCAL_SMB_PASSWORD'))}</b>${old?.hasPassword ? `<small>${esc(t('LOCAL_SMB_PASSWORD_SAVED'))}</small>` : ''}</span>
        <input id="lf-password" type="password" autocomplete="off" placeholder="${old?.hasPassword ? esc(t('LOCAL_SAVED')) : ''}" aria-label="${esc(t('LOCAL_SMB_PASSWORD'))}"></label>
        ${field('domain', t('LOCAL_SMB_DOMAIN'), 'text', t('OPTIONAL'))}</div>` : ''}
      <h2 class="section-title">${esc(t('LOCAL_FOLDER'))}</h2><p class="muted small" id="lf-where">${esc(f.source === 'smb' ? (f.share ? `\\\\${f.host}\\${f.share}\\${(f.path || '').replace(/\//g, '\\')}` : '') : f.path || t('LOCAL_CHOOSE_FOLDER'))}</p>
      <div class="set" id="lf-browser"><div class="r"><span class="grow muted">${esc(t('LOADING'))}</span></div></div>
      <button class="btn blue" id="lf-save">${esc(t('LOCAL_SAVE_SCAN'))}</button></div>`;
    ['name', 'host', 'share', 'user', 'password', 'domain'].forEach((k) => { const el = $(`#lf-${k}`); if (el) el.oninput = () => { f[k] = el.value; }; });
    $('#lf-kind').onchange = (e) => { f.kind = e.target.value; };
    $('#lf-source').onchange = (e) => { f.source = e.target.value; f.path = ''; draw(); };
    $('#lf-save').onclick = save;
    browse();
  };
  const where = () => { $('#lf-where').textContent = f.source === 'smb' ? (f.share ? `\\\\${f.host}\\${f.share}${f.path ? `\\${f.path.replace(/\//g, '\\')}` : ''}` : t('LOCAL_SMB_PICK_SHARE')) : (f.path || t('LOCAL_CHOOSE_FOLDER')); };
  async function browse() {
    const box = $('#lf-browser');
    if (!box) return;
    const rows = (folders, onOpen, up) => `${up ? `<button class="r setting-action" data-up="1"><span class="grow"><b>..</b><small>${esc(t('LOCAL_UP'))}</small></span>${ICON.back}</button>` : ''}
      ${folders.map((n, i) => `<button class="r setting-action" data-fo="${i}"><span class="grow"><b>${esc(n)}</b></span>${ICON.chev}</button>`).join('')}
      ${!folders.length ? `<div class="r"><span class="grow muted">${esc(t('LOCAL_NO_FOLDERS'))}</span></div>` : ''}`;
    try {
      if (f.source === 'device') {
        if (!f.path) {
          const { volumes, allFiles } = await api('/api/local/volumes');
          if (APP && !allFiles) { box.innerHTML = `<button class="r setting-action" onclick="window.Android.requestStorage()"><span class="grow"><b>${esc(t('LOCAL_NEED_FILES'))}</b><small>${esc(t('LOCAL_NEED_FILES_DESC'))}</small></span>${ICON.chev}</button>`; return; }
          box.innerHTML = rows(volumes.map((v) => `${v.name}${v.removable ? ' · USB / SD' : ''}`), null, false);
          box.querySelectorAll('[data-fo]').forEach((b) => { b.onclick = () => { f.path = volumes[+b.dataset.fo].path; where(); browse(); }; });
          return;
        }
        const res = await api(`/api/local/browse-device?path=${encodeURIComponent(f.path)}`);
        box.innerHTML = rows(res.folders, null, true) + (res.videos.length ? `<div class="r"><span class="grow muted small">${esc(t('LOCAL_N_VIDEOS', { n: res.videos.length }))}</span></div>` : '');
        box.querySelector('[data-up]').onclick = () => { f.path = res.parent || ''; where(); browse(); };
        box.querySelectorAll('[data-fo]').forEach((b) => { b.onclick = () => { f.path = `${res.path}/${res.folders[+b.dataset.fo]}`; where(); browse(); $('#lf-browser [data-up]')?.focus(); }; });
      } else {
        if (!f.host) { box.innerHTML = `<div class="r"><span class="grow muted">${esc(t('LOCAL_SMB_ENTER_HOST'))}</span></div><button class="r setting-action" id="lf-connect"><span class="grow"><b>${esc(t('LOCAL_SMB_CONNECT'))}</b></span>${ICON.chev}</button>`; $('#lf-connect').onclick = browse; return; }
        box.innerHTML = `<div class="r"><span class="grow muted">${esc(t('LOADING'))}</span></div>`;
        const res = await api('/api/local/smb', { id: old?.id, host: f.host, share: f.share, path: f.path, user: f.user, password: f.password, domain: f.domain });
        if (res.shares) {
          box.innerHTML = rows(res.shares, null, false);
          box.querySelectorAll('[data-fo]').forEach((b) => { b.onclick = () => { f.share = res.shares[+b.dataset.fo]; f.path = ''; const s = $('#lf-share'); if (s) s.value = f.share; where(); browse(); }; });
          return;
        }
        box.innerHTML = rows(res.folders, null, true);
        box.querySelector('[data-up]').onclick = () => { if (!f.path) { f.share = ''; const s = $('#lf-share'); if (s) s.value = ''; } else f.path = res.parent || ''; where(); browse(); };
        box.querySelectorAll('[data-fo]').forEach((b) => { b.onclick = () => { f.path = f.path ? `${f.path}/${res.folders[+b.dataset.fo]}` : res.folders[+b.dataset.fo]; where(); browse(); }; });
      }
    } catch (e) {
      box.innerHTML = `<div class="r"><span class="grow" style="color:var(--error)">${esc(e.message)}</span></div><button class="r setting-action" id="lf-retry"><span class="grow"><b>${esc(t('LOCAL_SMB_CONNECT'))}</b></span>${ICON.refresh}</button>`;
      $('#lf-retry').onclick = browse;
    }
  }
  async function save() {
    const btn = $('#lf-save');
    btn.disabled = true;
    try {
      if (!f.name.trim()) f.name = f.source === 'smb' ? (f.share || f.host) : (f.path.split('/').pop() || t('LOCAL_TITLE'));
      await api('/api/local/save', { id: old?.id, ...f });
      toast(t('LOCAL_SAVED_SCANNING'));
      location.hash = '#/local';
    } catch (e) { toast(e.message); btn.disabled = false; }
  }
  draw();
});

// 6.15: the floating glass header deepens its edge and shadow once content scrolls beneath it.
(() => {
  const update = () => document.body.classList.toggle('scrolled', (window.scrollY || document.documentElement.scrollTop || 0) > 6);
  window.addEventListener('scroll', update, { passive: true });
  window.addEventListener('hashchange', () => requestAnimationFrame(update));
  update();
})();
