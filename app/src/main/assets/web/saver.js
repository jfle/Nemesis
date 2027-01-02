'use strict';
/*
 * Screen saver (6.8). While nobody uses the app it shows backdrops from Continue watching, upcoming episodes and the
 * library, then fades to a near-black drifting clock and finally lets the screen sleep. Nothing stays still, so bright
 * menus and posters cannot burn into an OLED screen. Any key or touch returns to the same page with the same focus;
 * the key that wakes it does nothing else, except OK on a slide, which opens that title.
 */
(() => {
  if (!APP) return; // only inside the Android app, never in a paired browser or the Home Assistant panel
  const MIN = 60_000;
  const SLIDE_MS = 25_000;
  const SHIFT_MS = 60_000;
  const S = {
    lastInput: Date.now(), active: false, suspended: false, phase: '', startedAt: 0, dimAt: 0,
    slides: [], slidesAt: 0, index: -1, current: null, slideAt: 0, shiftAt: 0, statusAt: 0,
    layer: 0, before: null, swallowKeyUp: false, enabledWas: null,
  };
  const cfg = () => LIB?.settings || {};
  const enabled = () => cfg().screenSaver === true;

  const root = document.createElement('div');
  root.id = 'screensaver';
  root.hidden = true;
  root.setAttribute('aria-hidden', 'true');
  root.innerHTML = `<div class="ss-slide"></div><div class="ss-slide"></div><div class="ss-shade"></div>
    <div class="ss-info"><img class="ss-logo" alt=""><h2 class="ss-name"></h2><p class="ss-line"></p><p class="ss-hint"></p></div>
    <div class="ss-corner"><div class="ss-clock"></div><div class="ss-status"></div></div>`;
  document.body.appendChild(root);
  const layers = [...root.querySelectorAll('.ss-slide')];
  const info = $('.ss-info', root), corner = $('.ss-corner', root), clock = $('.ss-clock', root);

  const clockText = () => new Date().toLocaleTimeString(UI_LANG === 'el' ? 'el-GR' : [], { hour: 'numeric', minute: '2-digit' });
  const videoPlaying = () => [...document.querySelectorAll('video')].some((v) => !v.paused && !v.ended);
  const random = (n) => Math.round((Math.random() * 2 - 1) * n);

  function whenLabel(ms) {
    const day = (d) => new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
    const diff = Math.round((day(new Date(ms)) - day(new Date())) / 86_400_000);
    if (diff === 0) return t('SAVER_TODAY');
    if (diff === 1) return t('SAVER_TOMORROW');
    if (diff === -1) return t('SAVER_YESTERDAY');
    return new Date(ms).toLocaleDateString(UI_LANG === 'el' ? 'el-GR' : [], { weekday: 'long' });
  }
  function slideLine(s) {
    if (s.kind === 'upcoming') return [t('SAVER_NEW_EPISODE', { when: whenLabel(s.release) }), s.label].filter(Boolean).join(' · ');
    return s.label || '';
  }

  async function loadSlides() {
    if (cfg().saverContent === 'clock') { S.slides = []; return; }
    const content = cfg().saverContent || 'smart';
    if (S.slides.length && S.content === content && Date.now() - S.slidesAt < 10 * MIN) return;
    try {
      const { slides = [] } = await api('/api/screensaver');
      S.slides = slides; S.slidesAt = Date.now(); S.content = content;
    } catch { S.slides = []; }
  }

  function showSlide() {
    if (!S.slides.length) { setPhase('clock'); return; }
    S.index = (S.index + 1) % S.slides.length;
    const s = S.current = S.slides[S.index];
    S.layer ^= 1;
    const next = layers[S.layer], prev = layers[S.layer ^ 1];
    next.style.backgroundImage = `url("${String(s.background).replace(/["\\\n]/g, '')}")`;
    next.classList.remove('pan'); void next.offsetWidth; next.classList.add('pan');
    next.dataset.dir = String(S.index % 4);
    next.classList.add('show'); prev.classList.remove('show');
    const logo = $('.ss-logo', root);
    logo.hidden = !s.logo;
    $('.ss-name', root).hidden = !!s.logo;
    if (s.logo) { logo.src = s.logo; logo.onerror = () => { logo.hidden = true; $('.ss-name', root).hidden = false; }; }
    $('.ss-name', root).textContent = s.name || '';
    $('.ss-line', root).textContent = slideLine(s);
    S.slideAt = Date.now();
  }

  function setPhase(phase) {
    S.phase = phase;
    root.dataset.phase = phase;
    $('.ss-hint', root).textContent = phase === 'slides' ? t('SAVER_HINT') : t('SAVER_HINT_CLOCK');
    if (phase !== 'slides') { S.current = null; layers.forEach((l) => l.classList.remove('show')); }
    if (phase === 'dim' || phase === 'sleep') S.dimAt = S.dimAt || Date.now();
    shift(true);
  }

  /** Moves the text a little every minute; in the dark phases the clock wanders across the whole screen. */
  function shift(now = false) {
    if (!now && Date.now() - S.shiftAt < SHIFT_MS) return;
    S.shiftAt = Date.now();
    if (S.phase === 'dim' || S.phase === 'sleep' || S.phase === 'clock') {
      const w = Math.max(0, innerWidth - corner.offsetWidth - 80), h = Math.max(0, innerHeight - corner.offsetHeight - 80);
      corner.style.transform = `translate(${40 + Math.round(Math.random() * w)}px, ${40 + Math.round(Math.random() * h)}px)`;
      info.style.transform = '';
    } else {
      info.style.transform = `translate(${random(24)}px, ${random(16)}px)`;
      corner.style.transform = `translate(${random(24)}px, ${random(16)}px)`;
    }
  }

  async function updateStatus() {
    if (Date.now() - S.statusAt < MIN && S.statusAt) return;
    S.statusAt = Date.now();
    let text = '';
    try {
      const { jobs = [] } = await api('/api/library');
      const active = jobs.filter((j) => j.status === 'downloading');
      const total = active.reduce((n, j) => n + (j.total || 0), 0), done = active.reduce((n, j) => n + (j.bytes || 0), 0);
      if (active.length) text = t('SAVER_DOWNLOADING', { pct: total ? Math.floor(done / total * 100) : 0 });
    } catch { /* offline */ }
    $('.ss-status', root).textContent = text;
  }

  async function start() {
    if (S.active) return;
    S.active = true; S.startedAt = Date.now(); S.dimAt = 0; S.index = -1; S.current = null;
    S.before = document.activeElement;
    S.before?.blur?.();   // a focused text field must not leave its keyboard or OK-to-type state alive behind the saver
    clock.textContent = clockText();
    $('.ss-status', root).textContent = '';
    setPhase('clock');
    root.hidden = false;
    requestAnimationFrame(() => root.classList.add('on'));
    S.statusAt = 0; updateStatus();
    await loadSlides();
    if (!S.active) return;
    if (S.slides.length) { setPhase('slides'); showSlide(); }
  }

  function stop(open = null) {
    if (!S.active) return;
    S.active = false; S.phase = '';
    root.classList.remove('on');
    root.hidden = true;
    layers.forEach((l) => { l.classList.remove('show', 'pan'); l.style.backgroundImage = ''; });
    window.Android.screenSleep?.(false);
    S.lastInput = Date.now();
    if (open) location.hash = `#/title/${open.type}/${open.id}`;
    else if (S.before?.isConnected) S.before.focus({ preventScroll: true });
    S.before = null;
  }

  function tick() {
    const on = enabled();
    if (on !== S.enabledWas) { S.enabledWas = on; window.Android.screenSleep?.(false); } // phone: keep-screen-on follows the setting
    if (!S.active) {
      if (!on || S.suspended || document.hidden || videoPlaying()) { S.lastInput = Date.now(); return; }
      if (Date.now() - S.lastInput >= (cfg().saverDelay || 5) * MIN) start();
      return;
    }
    const now = Date.now(), dim = cfg().saverDim ?? 15, sleep = cfg().saverSleep ?? 15;
    clock.textContent = clockText();
    if (S.phase !== 'dim' && S.phase !== 'sleep' && dim > 0 && now - S.startedAt >= dim * MIN) setPhase('dim');
    // Without dimming, the wait for sleep counts from the start; otherwise "never dim" would also mean "never sleep".
    const from = S.phase === 'dim' ? S.dimAt : dim > 0 ? 0 : S.startedAt;
    if (from && S.phase !== 'sleep' && sleep > 0 && now - from >= sleep * MIN) { setPhase('sleep'); window.Android.screenSleep?.(true); }
    if (S.phase === 'slides' && now - S.slideAt >= SLIDE_MS) showSlide();
    if (S.phase === 'slides' || S.phase === 'clock') updateStatus();
    shift();
  }
  setInterval(tick, 5_000);

  const touched = () => { S.lastInput = Date.now(); };
  for (const type of ['pointerdown', 'wheel', 'touchstart', 'mousemove']) window.addEventListener(type, touched, { capture: true, passive: true });
  window.addEventListener('keydown', (event) => {
    S.lastInput = Date.now();
    if (!S.active) return;
    event.preventDefault(); event.stopImmediatePropagation();
    if (event.repeat) return;
    S.swallowKeyUp = true;
    const ok = event.key === 'Enter' || event.key === ' ' || event.keyCode === 23;
    stop(ok && S.phase === 'slides' ? S.current : null);
  }, true);
  window.addEventListener('keyup', (event) => {
    if (!S.swallowKeyUp) return;
    S.swallowKeyUp = false; event.preventDefault(); event.stopImmediatePropagation();
  }, true);
  root.addEventListener('click', (event) => { event.preventDefault(); event.stopPropagation(); stop(); });

  // Back on the remote only closes the screen saver.
  const back = window.appBack;
  window.appBack = () => { if (S.active) { stop(); return true; } return back ? back() : false; };
  // The app went to the background (a player or another app is on top): stop counting until it is back.
  window.saverSuspend = (suspended) => { S.suspended = suspended; if (suspended) stop(); S.lastInput = Date.now(); };
  window.screenSaverPreview = () => { S.slidesAt = 0; start(); };
})();
