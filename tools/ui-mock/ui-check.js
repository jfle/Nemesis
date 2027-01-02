'use strict';
/*
 * Automated UI regression checks for the 6.20 liquid glass + navigation redesign.
 *
 *   node tools/ui-mock/ui-check.js
 *   CHROME_PATH=/path/to/chrome node tools/ui-mock/ui-check.js
 *
 * Starts its own mock backend (tools/ui-mock/server.js) and drives headless Chromium through:
 *   - computed glass surfaces vs glass.js tokens at 0 / 38 / 70 / 100 transparency in dark + light,
 *     on TV 960x540, wide 1440x900 and phone 412x915;
 *   - real Settings sliders / colour swatches + persistence;
 *   - rail / drawer D-pad flows, focus return, active state and reachable Settings item;
 *   - wrapped Settings tab cloud (no clipping) on TV and phone;
 *   - returning from playback: title page behind the player, no rebuild of unchanged pages;
 *   - Greek labels, remote-browser variant (no Android bridge) and no horizontal page overflow.
 *
 * Needs Node 24+ and Playwright (or playwright-core) with Chromium/Chrome.
 */
const fs = require('fs');
const path = require('path');
const { spawn } = require('child_process');

function loadPlaywright() {
  for (const name of ['playwright', 'playwright-core']) {
    try { return require(name); } catch (e) { /* try next */ }
  }
  throw new Error('Playwright is not installed. Install playwright (or expose playwright-core on NODE_PATH).');
}
const { chromium } = loadPlaywright();
const CHROME = process.env.CHROME_PATH || (process.platform === 'win32' && fs.existsSync('C:/Program Files/Google/Chrome/Application/chrome.exe')
  ? 'C:/Program Files/Google/Chrome/Application/chrome.exe' : null);
const PORT = Number(process.env.UI_CHECK_PORT || 8137);
const BASE = `http://localhost:${PORT}`;
const WEB = path.resolve(__dirname, '..', '..', 'app', 'src', 'main', 'assets', 'web');
const OUT = process.env.UI_SHOTS ? path.resolve(process.env.UI_SHOTS) : null;
if (OUT) fs.mkdirSync(OUT, { recursive: true });

const TV = { name: 'tv', width: 960, height: 540, tv: true, app: true };
const WIDE = { name: 'wide', width: 1440, height: 900, tv: false, app: true };
const PHONE = { name: 'phone', width: 412, height: 915, tv: false, app: true };

let failures = 0, passes = 0;
function check(name, ok, info = '') {
  if (ok) { passes++; console.log(`PASS  ${name}`); }
  else { failures++; console.log(`FAIL  ${name}${info ? ' :: ' + info : ''}`); }
}
const near = (a, b, eps) => Math.abs(a - b) <= eps;
function parseColors(css) {
  const out = [];
  const re = /rgba?\(([^)]+)\)/g;
  let m;
  while ((m = re.exec(String(css || '')))) {
    const p = m[1].split(/[,\s/]+/).filter(Boolean).map(Number);
    if (p.length >= 3) out.push({ r: p[0], g: p[1], b: p[2], a: p.length > 3 ? p[3] : 1 });
  }
  return out;
}
function colorString(c) { return c ? `rgba(${c.r},${c.g},${c.b},${c.a})` : 'none'; }
function sameColors(actual, expected, epsAlpha = 0.02) {
  if (!actual || !expected || actual.length !== expected.length) return false;
  return actual.every((c, i) => Math.abs(c.r - expected[i].r) <= 3 && Math.abs(c.g - expected[i].g) <= 3 &&
    Math.abs(c.b - expected[i].b) <= 3 && near(c.a, expected[i].a, epsAlpha));
}
function checkColors(name, actual, expectedVars, expected) {
  const actualColors = parseColors(actual);
  const expectedColors = expectedVars.map((k) => parseColors(expected[k])[0]);
  check(name, sameColors(actualColors, expectedColors), `got ${actualColors.map(colorString).join(' / ') || actual}; want ${expectedColors.map(colorString).join(' / ')}`);
}

async function postConfig(patch) {
  const res = await fetch(BASE + '/api/config', { method: 'POST', headers: { 'Content-Type': 'application/json', 'X-Nemesis': '1' }, body: JSON.stringify(patch) });
  if (!res.ok) throw new Error('config POST failed: ' + res.status);
  return res.json();
}
async function getConfig() { return (await fetch(BASE + '/api/config')).json(); }
async function waitServer() {
  for (let i = 0; i < 60; i++) {
    try { const r = await fetch(BASE + '/api/config'); if (r.ok) return; } catch (e) { /* starting */ }
    await new Promise((r) => setTimeout(r, 150));
  }
  throw new Error('mock server did not start on ' + BASE);
}

function bridgeScript({ tv, theme, app }) {
  if (app) {
    window.Android = {
      isTelevision: () => tv, version: () => '6.20.0', isScreenPinned: () => false, isHomeApp: () => true,
      canRequestNotifications: () => true, setNavSounds: () => {}, navSound: () => {}, editableFocus: () => {},
      screenSleep: () => {}, setChromeTheme: () => {}, requestStorage: () => {}, requestNotifications: () => {},
      setScreenPinned: () => {}, play: () => {}, playOnline: () => {}, openTrailer: () => {}, choosePlayer: () => {},
      exportSubtitleForClaude: () => {}, importSubtitleFromClaude: () => {}, setupAioStreams: () => {}, voiceSearch: () => {},
    };
  }
  if (theme) localStorage.setItem('nemesis-theme', theme);
}
async function openPage(browser, profile, { theme = 'dark', app = true } = {}) {
  const ctx = await browser.newContext({ viewport: { width: profile.width, height: profile.height }, deviceScaleFactor: 1, colorScheme: theme === 'light' ? 'light' : 'dark' });
  const p = await ctx.newPage();
  p._errors = [];
  p.on('pageerror', (e) => p._errors.push('PAGEERROR ' + e.message));
  p.on('console', (m) => { if (m.type() === 'error' && !/Failed to load resource/.test(m.text())) p._errors.push('CONSOLE ' + m.text()); });
  await p.addInitScript(bridgeScript, { tv: profile.tv, theme, app });
  p._ctx = ctx;
  return p;
}
async function goto(p, hash, wait = 650) {
  await p.goto(`${BASE}/#/${hash}`, { waitUntil: 'domcontentloaded' });
  await p.waitForFunction(() => document.querySelector('#app')?.children.length > 0, null, { timeout: 8000 }).catch(() => {});
  await p.waitForTimeout(wait);
}
async function closePage(p) { await p._ctx.close(); }
async function shot(p, name) { if (OUT) await p.screenshot({ path: path.join(OUT, name + '.png') }); }

async function surfaceStyles(p, rail) {
  return p.evaluate((rail) => {
    const cs = (sel) => { const el = document.querySelector(sel); if (!el) return null; const s = getComputedStyle(el); return { bg: s.backgroundImage, color: s.backgroundColor, blur: s.backdropFilter || s.webkitBackdropFilter || '' }; };
    return {
      top: cs('.top'), nav: cs(rail ? '#navigation' : '#navigation.expanded'), bars: cs('.settings-tabs'),
      tab: cs('.settings-tab:not(.on)'), set: cs('.set'),
      vars: Object.fromEntries([...getComputedStyle(document.body)].filter((k) => k.startsWith('--lg-') || k.startsWith('--glass-')).map((k) => [k, getComputedStyle(document.body).getPropertyValue(k).trim()])),
      theme: document.documentElement.dataset.theme, rail: document.body.classList.contains('nav-rail'),
    };
  }, rail);
}
async function openSheetStyles(p) {
  await p.evaluate(() => {
    sheet('<h3>Automated check</h3><button class="opt"><span>First option</span></button><button class="opt"><span>Second option</span></button>');
    toast('Saved');
  });
  await p.waitForTimeout(260);
  return p.evaluate(() => {
    const cs = (sel) => { const el = document.querySelector(sel); if (!el) return null; const s = getComputedStyle(el); return { bg: s.backgroundImage, color: s.backgroundColor, blur: s.backdropFilter || s.webkitBackdropFilter || '' }; };
    return { sheet: cs('#sheet'), toast: cs('#toast'), backdrop: cs('#sheet-backdrop') };
  });
}

async function testGlass(browser) {
  console.log('\n== Glass material across devices, themes and transparency 0 / 38 / 70 / 100 ==');
  const matrix = {};
  for (const profile of [TV, WIDE, PHONE]) {
    for (const theme of ['dark', 'light']) {
      const light = theme === 'light';
      matrix[profile.name + '-' + theme] = {};
      for (const t of [0, 38, 70, 100]) {
        await postConfig({ glassTransparency: t, glassColor: '#232646', uiLanguage: 'en', uiZoom: 100 });
        const p = await openPage(browser, profile, { theme });
        await goto(p, 'settings', 750);
        const rail = profile.width >= 1000 || profile.tv;
        let styles;
        if (rail) {
          styles = await surfaceStyles(p, true);
          const expected = await p.evaluate(({ t, light }) => {
            const exp = AtlasGlass.tokens({ glassColor: '#232646', glassTransparency: t }, { light });
            const body = getComputedStyle(document.body);
            return { vars: exp.vars, layers: exp.alphas, mismatched: Object.entries(exp.vars).filter(([k, v]) => body.getPropertyValue(k).trim() !== v).map(([k, v]) => [k, body.getPropertyValue(k).trim(), v]) };
          }, { t, light });
          const tag = `${profile.name} ${theme} ${t}%`;
          check(`${tag}: JS tokens for all glass variables applied`, expected.mismatched.length === 0, JSON.stringify(expected.mismatched.slice(0, 3)));
          checkColors(`${tag}: header uses chrome tokens`, styles.top?.bg, ['--lg-chrome-top', '--lg-chrome-bottom'], styles.vars);
          checkColors(`${tag}: rail uses chrome tokens`, styles.nav?.bg, ['--lg-chrome-top', '--lg-chrome-bottom'], styles.vars);
          checkColors(`${tag}: settings tabs bar uses chrome tokens`, styles.bars?.bg, ['--lg-chrome-top', '--lg-chrome-bottom'], styles.vars);
          checkColors(`${tag}: inactive settings tab uses card token`, styles.tab?.color, ['--lg-card'], styles.vars);
          checkColors(`${tag}: settings card uses card gradient`, styles.set?.bg, ['--lg-card', '--lg-card-low'], styles.vars);
          const expectedBlur = profile.tv ? 'blur(18px)' : 'blur(22px)';
          check(`${tag}: header/rail/settings bar blur follows ${expectedBlur}`, [styles.top, styles.nav, styles.bars].every((s) => (s?.blur || '').includes(expectedBlur)), [styles.top?.blur, styles.nav?.blur, styles.bars?.blur].join(' | '));
          check(`${tag}: content cards never use live blur`, (styles.set?.blur || 'none') === 'none', styles.set?.blur);
          matrix[profile.name + '-' + theme][t] = { set: styles.set?.bg, top: styles.top?.bg, layers: expected.layers };
          await shot(p, `ui-${profile.name}-${theme}-settings-${t}`);
        } else {
          // Drawer mode: closed toggle = chrome; open drawer = overlay; content + bars remain the same.
          const closed = await p.evaluate(() => { const el = document.querySelector('#navigation:not(.expanded) #menu-toggle'); const s = getComputedStyle(el); return { bg: s.backgroundImage, blur: s.backdropFilter || s.webkitBackdropFilter || '' }; });
          const expected = await p.evaluate(({ t, light }) => {
            const exp = AtlasGlass.tokens({ glassColor: '#232646', glassTransparency: t }, { light });
            return { vars: exp.vars, layers: exp.alphas };
          }, { t, light });
          await p.click('#menu-toggle'); await p.waitForTimeout(420);
          styles = await surfaceStyles(p, false);
          const tag = `${profile.name} ${theme} ${t}%`;
          checkColors(`${tag}: floating Menu toggle uses chrome tokens`, closed.bg, ['--lg-chrome-top', '--lg-chrome-bottom'], styles.vars);
          check(`${tag}: floating Menu toggle uses chrome blur (22px)`, closed.blur.includes('blur(22px)'), closed.blur);
          checkColors(`${tag}: drawer uses overlay gradient tokens`, styles.nav?.bg, ['--lg-overlay-top', '--lg-overlay-mid', '--lg-overlay-bottom'], styles.vars);
          check(`${tag}: drawer blur is heavy (30px)`, (styles.nav?.blur || '').includes('blur(30px)'), styles.nav?.blur);
          checkColors(`${tag}: settings bars use chrome tokens`, styles.bars?.bg, ['--lg-chrome-top', '--lg-chrome-bottom'], styles.vars);
          checkColors(`${tag}: settings card uses card gradient`, styles.set?.bg, ['--lg-card', '--lg-card-low'], styles.vars);
          check(`${tag}: content cards never use live blur`, (styles.set?.blur || 'none') === 'none', styles.set?.blur);
          matrix[profile.name + '-' + theme][t] = { set: styles.set?.bg, top: closed.bg, layers: expected.layers };
          await shot(p, `ui-${profile.name}-${theme}-drawer-${t}`);
          await p.keyboard.press('Escape'); await p.waitForTimeout(250);
        }
        // Sheet + toast use overlay tokens; sheet blur follows device class.
        const sheetStyles = await openSheetStyles(p);
        const tag = `${profile.name} ${theme} ${t}%`;
        checkColors(`${tag}: action sheet uses overlay gradient tokens`, sheetStyles.sheet?.bg, ['--lg-overlay-top', '--lg-overlay-mid', '--lg-overlay-bottom'], styles.vars);
        checkColors(`${tag}: toast uses overlay tokens`, sheetStyles.toast?.bg, ['--lg-overlay-top', '--lg-overlay-bottom'], styles.vars);
        check(`${tag}: action sheet blur ${profile.tv ? 'lighter TV blur (18px)' : 'heavy blur (30px)'}`, (sheetStyles.sheet?.blur || '').includes(profile.tv ? 'blur(18px)' : 'blur(30px)'), sheetStyles.sheet?.blur);
        check(`${tag}: no page errors`, p._errors.length === 0, p._errors.slice(0, 3).join(' | '));
        await closePage(p);
      }
      // 0 % must be visibly more solid than 38 %, which is more solid than 70 %.
      const layerAlpha = (t, key) => matrix[profile.name + '-' + theme][t].layers[key];
      const text = `${profile.name} ${theme}`;
      check(`${text}: card, chrome and overlay opacity all fall from 0 % to 70 %`,
        layerAlpha(0, 'card') > layerAlpha(38, 'card') && layerAlpha(38, 'card') > layerAlpha(70, 'card') &&
        layerAlpha(0, 'chromeTop') > layerAlpha(38, 'chromeTop') && layerAlpha(38, 'chromeTop') > layerAlpha(70, 'chromeTop') &&
        layerAlpha(0, 'overlayTop') > layerAlpha(38, 'overlayTop') && layerAlpha(38, 'overlayTop') > layerAlpha(70, 'overlayTop'));
      check(`${text}: 0 % is fully solid for overlays/chrome and near-opaque for cards`,
        layerAlpha(0, 'overlayTop') === 1 && layerAlpha(0, 'chromeTop') === 1 && layerAlpha(0, 'card') >= 0.84);
      check(`${text}: 70 % cards keep a readable floor and stay translucent`,
        layerAlpha(70, 'card') >= (light ? 0.28 : 0.09) && layerAlpha(70, 'card') <= 0.36 && layerAlpha(70, 'overlayTop') <= (light ? 0.40 : 0.30));
      check(`${text}: 100 % clears menus and bars but keeps cards and buttons visible`,
        ['overlayTop', 'overlayMid', 'overlayBottom', 'chromeTop', 'chromeBottom'].every((k) => layerAlpha(100, k) === 0) &&
        layerAlpha(100, 'card') > 0.04 && layerAlpha(100, 'control') > 0.1);
      if (light) check(`${text}: light cards respond strongly (not pinned at 0.16 alpha)`,
        layerAlpha(0, 'card') - layerAlpha(38, 'card') > 0.25 && layerAlpha(38, 'card') - layerAlpha(70, 'card') > 0.2);
    }
  }
  // TV and wide use the same material recipe (only blur radius differs): identical tokens at each transparency.
  for (const theme of ['dark', 'light']) for (const t of [0, 38, 70, 100]) {
    check(`tv/wide parity ${theme} ${t}%: same card & overlay alpha`, !!(matrix['tv-' + theme][t] && matrix['wide-' + theme][t]) &&
      near(matrix['tv-' + theme][t].layers.card, matrix['wide-' + theme][t].layers.card, 1e-6) &&
      near(matrix['tv-' + theme][t].layers.overlayTop, matrix['wide-' + theme][t].layers.overlayTop, 1e-6));
  }
  // Custom tint flows from Config -> tokens -> computed surfaces.
  await postConfig({ glassTransparency: 38, glassColor: '#0c2d3e', uiLanguage: 'en', uiZoom: 100 });
  const custom = await openPage(browser, TV, { theme: 'dark' });
  await goto(custom, 'settings', 750);
  const customInfo = await custom.evaluate(() => {
    const exp = AtlasGlass.tokens({ glassColor: '#0c2d3e', glassTransparency: 38 }, { light: false });
    const mid = getComputedStyle(document.body).getPropertyValue('--lg-overlay-mid').trim();
    const top = getComputedStyle(document.querySelector('.top')).backgroundImage;
    return { mid, exp: exp.vars['--lg-overlay-mid'], top, rgb: parseCssColor(mid) };
    function parseCssColor(v) { const m = v.match(/rgba?\(([^)]+)\)/); return m ? m[1].split(',').map(Number).slice(0, 3) : null; }
  });
  check('custom tint #0c2d3e reaches body tokens', customInfo.mid === customInfo.exp && JSON.stringify(customInfo.rgb) === JSON.stringify([12, 45, 62]), customInfo.mid);
  checkColors('custom tint reaches header chrome gradient', customInfo.top, ['--lg-chrome-top', '--lg-chrome-bottom'], (await surfaceStyles(custom, true)).vars);
  await closePage(custom);
  await postConfig({ glassTransparency: 38, glassColor: '#232646' });
}

async function testScreenSaver(browser) {
  console.log('\n== Screen saver: settings reachable with the remote, and the screen may sleep ==');
  await postConfig({ glassTransparency: 38, uiLanguage: 'en', uiZoom: 100, screenSaver: true, saverDelay: 5, saverContent: 'clock', saverDim: 5, saverSleep: 5 });
  const p = await openPage(browser, TV);
  await goto(p, 'settings', 750);
  const at = () => p.evaluate(() => { const a = document.activeElement; return a.dataset.cfg || a.dataset.t || a.id || a.innerText || ''; });
  const walk = async (key) => { const seen = []; for (let i = 0; i < 70; i++) { await p.keyboard.press(key); await p.waitForTimeout(40); seen.push(await at()); } return seen; };
  const rows = ['screenSaver', 'saverDelay', 'saverContent', 'saverDim', 'saverSleep', 'saver-preview'];
  const inOrder = (seen, want) => { const idx = want.map((k) => seen.indexOf(k)); return idx.every((n, i) => n >= 0 && (!i || n > idx[i - 1])); };
  const down = await walk('ArrowDown');
  check('tv: Down alone reaches every screen saver setting in order', inOrder(down, rows), down.join(' > '));
  const up = await walk('ArrowUp');
  check('tv: Up alone goes back through every screen saver setting', inOrder(up, [...rows].reverse()), up.join(' > '));
  await p.focus('[data-cfg="saverSleep"]');
  await p.selectOption('[data-cfg="saverSleep"]', '30'); await p.waitForTimeout(400);
  check('tv: a changed setting is saved and keeps the focus', (await getConfig()).saverSleep === 30 && await at() === 'saverSleep', `${(await getConfig()).saverSleep} ${(await at()).slice(0, 40)}`);
  await closePage(p);

  // [dim, sleep, minutes after the saver starts when the screen must be allowed to sleep; 0 = never]
  for (const [dim, sleep, want] of [[5, 5, 10], [0, 5, 5], [15, 15, 30], [5, 0, 0]]) {
    await postConfig({ saverDim: dim, saverSleep: sleep });
    const q = await openPage(browser, TV);
    await q.clock.install();
    await q.addInitScript(() => { window.__sleep = []; window.Android.screenSleep = (v) => window.__sleep.push(v); });
    await goto(q, 'home', 300);
    await q.clock.runFor(2000);
    await q.evaluate(() => { window.screenSaverPreview(); window.__sleep.length = 0; });
    const asked = () => q.evaluate(() => window.__sleep.includes(true));
    await q.clock.runFor(Math.max(1, (want || 60) - 1) * 60_000);
    const early = await asked();
    await q.clock.runFor(70_000);
    const late = await asked();
    check(`tv: dim ${dim || 'never'}, sleep ${sleep || 'never'}: screen ${want ? `may sleep after ${want} min` : 'stays on'}`, !early && late === !!want, `early ${early} late ${late}`);
    await closePage(q);
  }
  await postConfig({ screenSaver: false, saverContent: 'smart', saverDim: 15, saverSleep: 15 });
}

async function testSettingsControls(browser) {
  console.log('\n== Real Settings controls: slider + colour swatches persist and apply ==');
  await postConfig({ glassTransparency: 38, glassColor: '#232646', uiLanguage: 'en', uiZoom: 100 });
  const p = await openPage(browser, TV, { theme: 'light' });
  await goto(p, 'settings', 750);
  const alphaOf = () => p.evaluate(() => getComputedStyle(document.body).getPropertyValue('--lg-card').trim());
  const initial = parseColors(await alphaOf())[0];
  check('light settings load at 38 % with a visible glass card', initial && near(initial.a, 0.561, 0.02), colorString(initial));
  await p.evaluate(() => { const r = document.querySelector('#glass-transparency'); r.value = '70'; r.dispatchEvent(new Event('input', { bubbles: true })); r.dispatchEvent(new Event('change', { bubbles: true })); });
  await p.waitForTimeout(450);
  const cfg70 = await getConfig();
  check('slider input updates preview immediately and POST saves 70 %', cfg70.glassTransparency === 70 && near(parseColors(await alphaOf())[0].a, 0.304, 0.02), `cfg=${cfg70.glassTransparency} alpha=${await alphaOf()}`);
  await p.reload({ waitUntil: 'domcontentloaded' }); await p.waitForTimeout(900);
  const persisted = parseColors(await p.evaluate(() => getComputedStyle(document.body).getPropertyValue('--lg-card').trim()))[0];
  check('70 % light card persists after reload and renders near 0.30 alpha', persisted && near(persisted.a, 0.304, 0.03), colorString(persisted));
  check('slider goes up to 100 %', await p.evaluate(() => document.querySelector('#glass-transparency').max) === '100');
  await p.click('[data-glass-color="#0c2d3e"]'); await p.waitForTimeout(450);
  const cfgColor = await getConfig();
  const oceanInfo = await p.evaluate(() => ({
    actual: getComputedStyle(document.body).getPropertyValue('--lg-overlay-mid').trim(),
    expected: AtlasGlass.tokens({ glassColor: '#0c2d3e', glassTransparency: 70 }, { light: true }).vars['--lg-overlay-mid'],
  }));
  const ocean = parseColors(oceanInfo.actual)[0], oceanExpected = parseColors(oceanInfo.expected)[0];
  check('colour swatch saves Ocean tint and updates tokens (white-mixed in light theme, glass alpha kept)',
    cfgColor.glassColor === '#0c2d3e' && sameColors([ocean], [oceanExpected]) && ocean && near(ocean.a, 0.42, 0.02), `${colorString(ocean)} vs ${colorString(oceanExpected)} cfg=${cfgColor.glassColor}`);
  check('no page errors while changing glass settings', p._errors.length === 0, p._errors.join(' | '));
  await closePage(p);
  await postConfig({ glassTransparency: 38, glassColor: '#232646' });
}

async function testRail(browser) {
  console.log('\n== TV / wide rail navigation (D-pad + visibility) ==');
  await postConfig({ glassTransparency: 38, glassColor: '#232646', uiLanguage: 'en', uiZoom: 100 });
  for (const profile of [TV, WIDE]) {
    const p = await openPage(browser, profile, { theme: 'dark' });
    await goto(p, 'home', 800);
    const tag = `${profile.name} rail`;
    const railInfo = await p.evaluate(() => {
      const nav = document.querySelector('#navigation').getBoundingClientRect();
      const links = [...document.querySelectorAll('#tabs a')].map((a) => ({ tab: a.dataset.tab, r: a.getBoundingClientRect(), active: a.classList.contains('on'), visible: a.getClientRects().length > 0 }));
      const toggle = document.querySelector('#menu-toggle').getBoundingClientRect();
      return { body: document.body.classList.contains('nav-rail'), toggleVisible: toggle.width > 0 && toggle.height > 0, nav, links, navClientH: document.querySelector('#navigation').clientHeight, navScrollH: document.querySelector('#navigation').scrollHeight };
    });
    check(`${tag}: body uses persistent rail and hides the overlay Menu button`, railInfo.body && !railInfo.toggleVisible);
    check(`${tag}: all 9 destinations including Settings fit inside the rail`, railInfo.links.length === 9 && railInfo.links.every((l) => l.visible && l.r.top >= railInfo.nav.top - 1 && l.r.bottom <= railInfo.nav.bottom + 1 && l.r.left >= railInfo.nav.left - 1 && l.r.right <= railInfo.nav.right + 1) && railInfo.navScrollH <= railInfo.navClientH + 1,
      railInfo.links.map((l) => `${l.tab}:${Math.round(l.r.top)}-${Math.round(l.r.bottom)}`).join(' '));
    check(`${tag}: Home is the active item on the Home page`, railInfo.links.filter((l) => l.active).map((l) => l.tab).join(',') === 'home');
    // Left from content enters the rail, Up/Down moves, Right returns to the exact control.
    await p.focus('.home-feature a'); await p.waitForTimeout(60);
    await p.keyboard.press('ArrowLeft'); await p.waitForTimeout(120);
    let st = await p.evaluate(() => ({ inRail: !!document.activeElement.closest('#tabs'), tab: document.activeElement.dataset?.tab, outline: getComputedStyle(document.activeElement).outlineStyle }));
    check(`${tag}: ArrowLeft at the content edge focuses the active rail item`, st.inRail && st.tab === 'home', JSON.stringify(st));
    check(`${tag}: focused rail item shows a visible focus ring`, st.outline === 'solid');
    await p.keyboard.press('ArrowDown'); await p.waitForTimeout(80);
    const down = await p.evaluate(() => document.activeElement.dataset?.tab);
    await p.keyboard.press('ArrowUp'); await p.waitForTimeout(80);
    const up = await p.evaluate(() => document.activeElement.dataset?.tab);
    check(`${tag}: Down/Up move between rail destinations`, down === 'library' && up === 'home', `${down}, ${up}`);
    await p.keyboard.press('ArrowRight'); await p.waitForTimeout(150);
    const returned = await p.evaluate(() => document.activeElement.matches('.home-feature a'));
    check(`${tag}: Right returns focus to the content control that opened the rail`, returned);
    await p.keyboard.press('ArrowLeft'); await p.waitForTimeout(100);
    await p.keyboard.press('ArrowDown'); await p.waitForTimeout(80);
    await p.keyboard.press('Enter'); await p.waitForTimeout(900);
    const afterEnter = await p.evaluate(() => ({ hash: location.hash, title: document.querySelector('.top h1')?.textContent?.trim(), active: document.querySelector('#tabs a.on')?.dataset.tab, focusInRail: !!document.activeElement.closest('#tabs'), focusInApp: !!document.activeElement.closest('#app') }));
    check(`${tag}: Enter opens Library from the rail`, afterEnter.hash === '#/library' && afterEnter.title === 'My Library' && afterEnter.active === 'library', JSON.stringify(afterEnter));
    check(`${tag}: after navigation focus moves into the page content`, !afterEnter.focusInRail && afterEnter.focusInApp, JSON.stringify(afterEnter));
    // Settings destination reachable via keyboard: Enter on Settings.
    await p.keyboard.press('Tab'); // harmless; next we use direct rail flow: focus content then ArrowLeft, then Down steps / click Settings link
    await p.focus('.top, #app'); // no-op fallback if not focusable
    await p.evaluate(() => document.querySelector('#tabs a[data-tab="settings"]').focus());
    await p.keyboard.press('Enter'); await p.waitForTimeout(900);
    const onSettings = await p.evaluate(() => ({ hash: location.hash, title: document.querySelector('.top h1')?.textContent?.trim(), active: document.querySelector('#tabs a.on')?.dataset.tab }));
    check(`${tag}: Settings destination opens the Settings page and stays highlighted`, onSettings.hash === '#/settings' && onSettings.title === 'Settings' && onSettings.active === 'settings', JSON.stringify(onSettings));
    // Wrapped settings tabs cloud: no clipping, all 10 reachable by D-pad, rows move with Up/Down.
    const tabsInfo = await p.evaluate(() => {
      const bar = document.querySelector('.settings-tabs').getBoundingClientRect();
      const barEl = document.querySelector('.settings-tabs');
      const tabs = [...document.querySelectorAll('.settings-tab')].map((b) => ({ key: b.dataset.settingsTab, r: b.getBoundingClientRect(), top: Math.round(b.getBoundingClientRect().top), text: b.textContent.trim() }));
      return { bar: { l: bar.left, r: bar.right, t: bar.top, b: bar.bottom, h: bar.height }, tabs, rows: [...new Set(tabs.map((t) => t.top))].length, clientW: barEl.clientWidth, scrollW: barEl.scrollWidth, overflow: getComputedStyle(barEl).overflowX };
    });
    check(`${tag}: all 10 settings tabs fit inside the wrapped tab cloud, none clipped`, tabsInfo.tabs.length === 10 &&
      tabsInfo.tabs.every((t) => t.r.left >= tabsInfo.bar.l - 1 && t.r.right <= tabsInfo.bar.r + 1 && t.r.top >= tabsInfo.bar.t - 1 && t.r.bottom <= tabsInfo.bar.b + 1) &&
      tabsInfo.scrollW <= tabsInfo.clientW + 1, `h=${tabsInfo.bar.h} rows=${tabsInfo.rows} sw=${tabsInfo.scrollW}/${tabsInfo.clientW}`);
    if (profile.tv) check(`${tag}: 960x540 wraps the tabs into multiple rows (no hidden tabs)`, tabsInfo.rows >= 2 && tabsInfo.bar.h > 62, `rows=${tabsInfo.rows} h=${tabsInfo.bar.h}`);
    await p.focus('[data-settings-tab="general"]'); await p.keyboard.press('ArrowRight'); await p.waitForTimeout(100);
    const rightTab = await p.evaluate(() => document.activeElement.dataset?.settingsTab);
    check(`${tag}: Right moves from General to Xiaomi remote tab`, rightTab === 'remote', String(rightTab));
    await p.focus('[data-settings-tab="general"]'); await p.keyboard.press('ArrowDown'); await p.waitForTimeout(100);
    const downTab = await p.evaluate(() => { const el = document.activeElement; const bar = document.querySelector('.settings-tabs').getBoundingClientRect(); return { key: el.dataset?.settingsTab, text: (el.getAttribute('aria-label') || el.textContent || '').trim().slice(0, 30), inBar: !!el.closest('.settings-tabs'), inApp: !!el.closest('#app'), top: el.getBoundingClientRect().top, barTop: bar.top, barBottom: bar.bottom }; });
    if (tabsInfo.rows > 1) check(`${tag}: Down from the first settings row moves to a tab in the wrapped second row`, downTab.inBar && downTab.key !== 'general' && downTab.top > downTab.barTop + 20, JSON.stringify(downTab));
    else check(`${tag}: in a single-row tab cloud, Down moves to content below the tabs`, !downTab.inBar && downTab.inApp && downTab.top >= downTab.barBottom - 2, JSON.stringify(downTab));
    // Glass transparency slider: Left/Right change its value; Down/Up leave the row instead of trapping the remote.
    await p.focus('#glass-transparency'); await p.waitForTimeout(80);
    const sliderBefore = Number(await p.evaluate(() => document.querySelector('#glass-transparency').value));
    await p.keyboard.press('ArrowRight'); await p.waitForTimeout(250);
    const sliderAfter = await p.evaluate(() => ({ value: Number(document.querySelector('#glass-transparency').value), focused: document.activeElement?.id }));
    check(`${tag}: Right on the transparency slider changes its value and keeps focus`, sliderAfter.value > sliderBefore && sliderAfter.focused === 'glass-transparency', `${sliderBefore} -> ${sliderAfter.value}, focus=${sliderAfter.focused}`);
    await p.keyboard.press('ArrowLeft'); await p.waitForTimeout(300);
    await p.keyboard.press('ArrowDown'); await p.waitForTimeout(150);
    const belowSlider = await p.evaluate(() => { const el = document.activeElement; const s = document.querySelector('#glass-transparency').getBoundingClientRect(); const r = el.getBoundingClientRect(); return { id: el.id, same: el.id === 'glass-transparency', below: r.top > s.top, label: (el.getAttribute('aria-label') || el.textContent || '').trim().slice(0, 40) }; });
    check(`${tag}: Down leaves the transparency slider for the next row`, !belowSlider.same && belowSlider.below, JSON.stringify(belowSlider));
    await p.keyboard.press('ArrowUp'); await p.waitForTimeout(120);
    check(`${tag}: Up returns from the next row to the transparency slider`, await p.evaluate(() => document.activeElement?.id === 'glass-transparency'));
    check(`${tag}: no page errors during rail navigation`, p._errors.length === 0, p._errors.join(' | '));
    await shot(p, `ui-${profile.name}-rail-settings`);
    await closePage(p);
  }
}

async function testDrawer(browser) {
  console.log('\n== Phone / short-window drawer navigation ==');
  await postConfig({ glassTransparency: 38, glassColor: '#232646', uiLanguage: 'en', uiZoom: 100 });
  const profiles = [PHONE, { name: 'short', width: 900, height: 540, tv: false, app: true }];
  for (const profile of profiles) {
    const p = await openPage(browser, profile, { theme: 'dark' });
    await goto(p, 'home', 800);
    const tag = `${profile.name} drawer`;
    const closed = await p.evaluate(() => {
      const top = document.querySelector('.top').getBoundingClientRect();
      const togg = document.querySelector('#menu-toggle').getBoundingClientRect();
      const h1 = document.querySelector('.top h1').getBoundingClientRect();
      return { rail: document.body.classList.contains('nav-rail'), top: { l: top.left, r: top.right, t: top.top, b: top.bottom }, togg: { l: togg.left, r: togg.right, t: togg.top, b: togg.bottom, w: togg.width, h: togg.height }, h1: { l: h1.left, r: h1.right }, label: document.querySelector('#menu-toggle').getAttribute('aria-label'), text: document.querySelector('#menu-toggle span').textContent, docW: document.documentElement.scrollWidth, viewW: document.documentElement.clientWidth };
    });
    check(`${tag}: phone/short layout is a drawer (not rail)`, !closed.rail);
    check(`${tag}: icon-only Menu button sits inside the header bar and does not cover the title`, closed.togg.w <= 46 && closed.togg.t >= closed.top.t - 1 && closed.togg.b <= closed.top.b + 1 && closed.togg.r <= closed.h1.l, JSON.stringify(closed));
    check(`${tag}: Menu button has accessible name and no horizontal overflow`, closed.label === 'Menu' && closed.text === 'Menu' && closed.docW <= closed.viewW + 1, `${closed.label}/${closed.text} ${closed.docW}/${closed.viewW}`);
    // Keyboard entry from content opens the drawer, focuses the active item; Right closes and returns focus.
    await p.focus('.home-feature a'); await p.waitForTimeout(80);
    await p.keyboard.press('ArrowLeft'); await p.waitForTimeout(450);
    let open = await p.evaluate(() => {
      const nav = document.querySelector('#navigation'); const r = nav.getBoundingClientRect();
      const links = [...document.querySelectorAll('#tabs a')].map((a) => ({ tab: a.dataset.tab, r: a.getBoundingClientRect(), visible: a.getClientRects().length > 0 }));
      const toggle = document.querySelector('#menu-toggle');
      return { expanded: nav.classList.contains('expanded'), hiddenShade: document.querySelector('#menu-shade').hidden, role: nav.getAttribute('role'), modal: nav.getAttribute('aria-modal'), activeInTabs: !!document.activeElement.closest('#tabs'), activeTab: document.activeElement.dataset?.tab, label: toggle.getAttribute('aria-label'), text: toggle.querySelector('span').textContent, links, r, vh: innerHeight, vw: innerWidth, guide: getComputedStyle(document.querySelector('.nav-guide')).display, inert: document.querySelector('#app').inert, overflowY: getComputedStyle(document.querySelector('#tabs')).overflowY };
    });
    check(`${tag}: ArrowLeft at edge opens the drawer dialog and focuses the active link`, open.expanded && !open.hiddenShade && open.role === 'dialog' && open.modal === 'true' && open.activeInTabs && open.activeTab === 'home' && open.inert, JSON.stringify({ expanded: open.expanded, activeTab: open.activeTab, role: open.role }));
    check(`${tag}: Close button label changes and drawer fits inside the viewport`, open.label === 'Close' && open.text === 'Close' && open.r.top >= 0 && open.r.left >= 0 && open.r.bottom <= open.vh + 1 && open.r.right <= open.vw + 1, `${open.label}/${open.text} rect=${JSON.stringify(open.r)} vh=${open.vh}`);
    // Walk to Settings by keyboard (wrapped/scrolling list must keep it visible). Starting focus can be active link; ensure Home first.
    await p.evaluate(() => document.querySelector('#tabs a[data-tab="home"]').focus());
    for (let i = 0; i < 8; i++) { await p.keyboard.press('ArrowDown'); await p.waitForTimeout(50); }
    const walked = await p.evaluate(() => { const a = document.activeElement; const r = a.getBoundingClientRect(); const n = document.querySelector('#navigation').getBoundingClientRect(); const guide = getComputedStyle(document.querySelector('.nav-guide')).display; return { tab: a.dataset?.tab, top: r.top, bottom: r.bottom, navTop: n.top, navBottom: n.bottom, guide, scrollable: document.querySelector('#tabs').scrollHeight > document.querySelector('#tabs').clientHeight + 1, navScrollable: document.querySelector('#tabs').scrollTop }; });
    check(`${tag}: eight Down presses reach Settings and it scrolls into view`, walked.tab === 'settings' && walked.top >= walked.navTop - 1 && walked.bottom <= walked.navBottom + 1, JSON.stringify(walked));
    if (profile.height <= 640) check(`${tag}: keyboard guide hidden on short screens to leave room for links`, walked.guide === 'none');
    await p.keyboard.press('ArrowRight'); await p.waitForTimeout(300);
    const closedAgain = await p.evaluate(() => ({ expanded: document.querySelector('#navigation').classList.contains('expanded'), shadeHidden: document.querySelector('#menu-shade').hidden, inert: document.querySelector('#app').inert, focusHomeLink: document.activeElement.matches('.home-feature a'), label: document.querySelector('#menu-toggle').getAttribute('aria-label') }));
    check(`${tag}: Right closes the drawer and returns focus to the content control`, !closedAgain.expanded && closedAgain.shadeHidden && !closedAgain.inert && closedAgain.focusHomeLink && closedAgain.label === 'Menu', JSON.stringify(closedAgain));
    // Click toggle, then Escape closes.
    await p.click('#menu-toggle'); await p.waitForTimeout(350);
    await p.keyboard.press('Escape'); await p.waitForTimeout(250);
    check(`${tag}: Escape closes the open drawer`, await p.evaluate(() => !document.querySelector('#navigation').classList.contains('expanded') && document.querySelector('#menu-shade').hidden));
    // Title page back button must not sit under the floating Menu button.
    await goto(p, 'title/series/tt1000003', 800);
    const titlePos = await p.evaluate(() => { const t = document.querySelector('#menu-toggle').getBoundingClientRect(); const b = document.querySelector('.mtop .back').getBoundingClientRect(); return { tRight: t.right, bLeft: b.left, gap: b.left - t.right, visible: b.width > 0 && t.width > 0 }; });
    check(`${tag}: title-page Back button clears the floating Menu button`, titlePos.visible && titlePos.gap >= 8, JSON.stringify(titlePos));
    await closePage(p);
  }
  // Settings tabs on phone: wrapped cloud, no horizontal clipping.
  const p = await openPage(browser, PHONE, { theme: 'dark' });
  await goto(p, 'settings', 750);
  const tabsInfo = await p.evaluate(() => {
    const barEl = document.querySelector('.settings-tabs'); const bar = barEl.getBoundingClientRect();
    const tabs = [...document.querySelectorAll('.settings-tab')].map((b) => ({ key: b.dataset.settingsTab, r: b.getBoundingClientRect() }));
    return { bar: { l: bar.left, r: bar.right, t: bar.top, b: bar.bottom, h: bar.height }, tabs, clientW: barEl.clientWidth, scrollW: barEl.scrollWidth, docW: document.documentElement.scrollWidth, viewW: document.documentElement.clientWidth };
  });
  check('phone settings: all 10 tabs wrap inside the cloud with no clipping or page overflow', tabsInfo.tabs.length === 10 && tabsInfo.tabs.every((t) => t.r.left >= tabsInfo.bar.l - 1 && t.r.right <= tabsInfo.bar.r + 1 && t.r.top >= tabsInfo.bar.t - 1 && t.r.bottom <= tabsInfo.bar.b + 1) && tabsInfo.scrollW <= tabsInfo.clientW + 1 && tabsInfo.docW <= tabsInfo.viewW + 1, `h=${tabsInfo.bar.h} sw=${tabsInfo.scrollW}/${tabsInfo.clientW} doc=${tabsInfo.docW}/${tabsInfo.viewW}`);
  await closePage(p);
}

async function testColumnsAndZoom(browser) {
  console.log('\n== Title page column D-pad + uiZoom edge ==');
  await postConfig({ glassTransparency: 38, glassColor: '#232646', uiLanguage: 'en', uiZoom: 100 });
  const p = await openPage(browser, TV, { theme: 'dark' });
  await goto(p, 'title/series/tt1000003', 850);
  await p.focus('.mright [data-ep="tt1000003:1:1"]'); await p.waitForTimeout(60);
  let stayedRight = true;
  for (let i = 0; i < 5; i++) {
    await p.keyboard.press('ArrowDown'); await p.waitForTimeout(70);
    if (!(await p.evaluate(() => !!document.activeElement.closest('.mright')))) { stayedRight = false; break; }
  }
  check('side-by-side title panels: Down stays inside the episodes column', stayedRight);
  await p.keyboard.press('ArrowUp'); await p.waitForTimeout(70);
  check('side-by-side title panels: Up stays inside the episodes column', await p.evaluate(() => !!document.activeElement.closest('.mright')));
  await p.focus('.mleft [data-srv], .mleft .mact'); await p.waitForTimeout(60);
  await p.keyboard.press('ArrowDown'); await p.waitForTimeout(70);
  check('side-by-side title panels: Down inside the details column does not jump to episodes', await p.evaluate(() => !document.activeElement.closest('.mright') && (!!document.activeElement.closest('.mleft') || document.activeElement.closest('.mleft') === null)));
  await closePage(p);

  // uiZoom 130%: everything is larger; the rail must scroll to the focused destination and pages must not overflow sideways.
  await postConfig({ uiZoom: 130, uiLanguage: 'en' });
  const z = await openPage(browser, TV, { theme: 'dark' });
  await goto(z, 'home', 850);
  check('uiZoom 130% TV: Home has no horizontal overflow', await z.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth + 1));
  await z.focus('.home-feature a'); await z.keyboard.press('ArrowLeft'); await z.waitForTimeout(80);
  for (let i = 0; i < 8; i++) { await z.keyboard.press('ArrowDown'); await z.waitForTimeout(45); }
  const zInfo = await z.evaluate(() => { const a = document.activeElement, r = a.getBoundingClientRect(), n = document.querySelector('#navigation').getBoundingClientRect(), tabs = document.querySelector('#tabs'); return { tab: a.dataset?.tab, top: r.top, bottom: r.bottom, navTop: n.top, navBottom: n.bottom, scrolled: tabs.scrollTop > 0 }; });
  check('uiZoom 130% TV: focusing Settings scrolls the rail so Settings stays visible', zInfo.tab === 'settings' && zInfo.top >= zInfo.navTop - 1 && zInfo.bottom <= zInfo.navBottom + 1 && zInfo.scrolled, JSON.stringify(zInfo));
  await z.keyboard.press('Enter'); await z.waitForTimeout(850);
  check('uiZoom 130% TV: Settings still opens with no horizontal overflow', await z.evaluate(() => location.hash === '#/settings' && document.documentElement.scrollWidth <= document.documentElement.clientWidth + 1));
  await closePage(z);
  const zp = await openPage(browser, PHONE, { theme: 'dark' });
  await goto(zp, 'settings', 850);
  const phoneZoom = await zp.evaluate(() => { const t = document.querySelector('.settings-tabs'); return { docW: document.documentElement.scrollWidth, viewW: document.documentElement.clientWidth, tabW: t.scrollWidth, tabC: t.clientWidth }; });
  check('uiZoom 130% phone: Settings tabs wrap with no horizontal overflow', phoneZoom.docW <= phoneZoom.viewW + 1 && phoneZoom.tabW <= phoneZoom.tabC + 1, JSON.stringify(phoneZoom));
  await closePage(zp);
  await postConfig({ uiZoom: 100, uiLanguage: 'en' });
}

async function testGreekAndRemote(browser) {
  console.log('\n== Greek labels + remote-browser variant ==');
  await postConfig({ glassTransparency: 38, glassColor: '#232646', uiLanguage: 'el', uiZoom: 100 });
  const tv = await openPage(browser, TV, { theme: 'dark' });
  await goto(tv, 'home', 850);
  const greekRail = await tv.evaluate(() => ({ labels: [...document.querySelectorAll('#tabs a span')].map((s) => s.textContent.trim()), active: document.querySelector('#tabs a.on')?.dataset.tab }));
  check('Greek rail labels are translated and all fit', greekRail.labels.includes('Αρχική') && greekRail.labels.includes('Ρυθμίσεις') && greekRail.labels.length === 9, greekRail.labels.join(','));
  await goto(tv, 'settings', 850);
  const greekTabs = await tv.evaluate(() => { const bar = document.querySelector('.settings-tabs').getBoundingClientRect(); const el = document.querySelector('.settings-tabs'); return { tabs: [...document.querySelectorAll('.settings-tab')].map((b) => ({ r: b.getBoundingClientRect(), text: b.textContent.trim() })), bar, clientW: el.clientWidth, scrollW: el.scrollWidth }; });
  check('Greek settings tabs stay inside the wrapped cloud without clipping', greekTabs.tabs.every((t) => t.r.left >= greekTabs.bar.left - 1 && t.r.right <= greekTabs.bar.right + 1 && t.r.bottom <= greekTabs.bar.bottom + 1) && greekTabs.scrollW <= greekTabs.clientW + 1 && greekTabs.tabs.some((t) => t.text === 'Ρυθμίσεις' || t.text.includes('Γενικά') || t.text.includes('Γλώσσα') || t.text.length > 0), JSON.stringify(greekTabs.tabs.map((t) => t.text)));
  check('Greek TV page has no errors', tv._errors.length === 0, tv._errors.join(' | '));
  await closePage(tv);
  const phone = await openPage(browser, PHONE, { theme: 'dark' });
  await goto(phone, 'home', 850);
  const greekPhone = await phone.evaluate(() => ({ labels: [...document.querySelectorAll('#tabs a span')].map((s) => s.textContent.trim()), label: document.querySelector('#menu-toggle').getAttribute('aria-label'), text: document.querySelector('#menu-toggle span').textContent }));
  check('Greek phone menu keeps translated labels and accessible name', greekPhone.labels.includes('Αρχική') && greekPhone.label === greekPhone.text && greekPhone.label === 'Μενού', JSON.stringify({ label: greekPhone.label, text: greekPhone.text }));
  await phone.click('#menu-toggle'); await phone.waitForTimeout(350);
  const closedLabel = await phone.evaluate(() => ({ label: document.querySelector('#menu-toggle').getAttribute('aria-label'), text: document.querySelector('#menu-toggle span').textContent }));
  check('Greek phone Close label is translated', closedLabel.label === 'Κλείσιμο' && closedLabel.text === 'Κλείσιμο', JSON.stringify(closedLabel));
  await closePage(phone);
  await postConfig({ uiLanguage: 'en' });

  // Remote-browser variant: APP=false (no window.Android), no errors, responsive rail/drawer applies.
  for (const entry of [{ profile: { name: 'remote-wide', width: 1440, height: 900, tv: false, app: false }, rail: true }, { profile: { name: 'remote-phone', width: 412, height: 915, tv: false, app: false }, rail: false }]) {
    const p = await openPage(browser, entry.profile, { theme: 'dark', app: false });
    await goto(p, 'home', 800);
    const info = await p.evaluate(() => ({ rail: document.body.classList.contains('nav-rail'), hasAndroid: !!window.Android, top: document.querySelector('.top') ? getComputedStyle(document.querySelector('.top')).backgroundImage : '', docW: document.documentElement.scrollWidth, viewW: document.documentElement.clientWidth }));
    check(`${entry.profile.name}: responsive ${entry.rail ? 'rail' : 'drawer'} without Android bridge, no errors`, info.rail === entry.rail && !info.hasAndroid && p._errors.length === 0 && info.docW <= info.viewW + 1 && /rgba?\(/.test(info.top), JSON.stringify(info));
    await closePage(p);
  }
}

async function testPageSmoke(browser) {
  console.log('\n== Page smoke, overflow and sheets across representative routes ==');
  await postConfig({ glassTransparency: 38, glassColor: '#232646', uiLanguage: 'en', uiZoom: 100 });
  const routes = ['home', 'library', 'discover', 'search', 'explore', 'downloads', 'local', 'apps', 'settings', 'title/movie/tt1000001', 'title/series/tt1000003', 'calendar', 'sources', 'about', 'config-master', 'categories', 'ai', 'remote-buttons'];
  for (const profile of [TV, PHONE]) {
    const p = await openPage(browser, profile, { theme: 'dark' });
    let bad = [];
    for (const hash of routes) {
      p._errors.length = 0;
      await goto(p, hash, 550);
      const info = await p.evaluate(() => ({ docW: document.documentElement.scrollWidth, viewW: document.documentElement.clientWidth, bodyText: (document.querySelector('#app')?.innerText || '').trim().length, unable: (document.querySelector('#app')?.innerText || '').includes('Unable to load page') }));
      if (info.docW > info.viewW + 1 || info.unable || info.bodyText < 20 || p._errors.length) bad.push(`${hash}:${JSON.stringify(info)}:${p._errors.join('|')}`);
    }
    check(`${profile.name}: representative pages render with no horizontal overflow, errors or load-failure text`, bad.length === 0, bad.slice(0, 3).join(' ; '));
    await closePage(p);
  }
}

// Closing a player resumes the app and reconnects the change feed: appResume once and serverChanged twice.
async function playerClosed(p) {
  for (const call of ['appResume', 'serverChanged', 'serverChanged']) { await p.evaluate((c) => window[c](), call); await p.waitForTimeout(250); }
  await p.waitForTimeout(500);
}
async function testPicks(browser) {
  for (const screen of [TV, PHONE]) {
    const p = await openPage(browser, screen);
    let profileId = 'a', ids = [1, 2], calls = 0, slow = false;
    const card = n => ({ title: `Film ${n}`, mediaType: 'movie', tmdbId: String(n), imdbId: `tt100000${n}`, why: { note: `Ίδιο δίλημμα ${n}` } });
    const options = { enabled: true, genres: [], themes: [], shelves: [], providers: [], ai: true };
    await p.route('**/api/server/status', r => r.fulfill({ json: { signedIn: true, profileId, profile: 'same name' } }));
    await p.route('**/api/explore/**', async r => {
      const op = new URL(r.request().url()).pathname.split('/').pop();
      if (op === 'options') return r.fulfill({ json: options });
      if (op === 'feedback') { ids = [4]; return r.fulfill({ json: {} }); }
      if (op === 'ask') {
        const { personal, text } = r.request().postDataJSON();
        return r.fulfill({ json: { ai: personal, filters: personal ? {} : { text }, results: ids.map(card) } });
      }
      if (op !== 'home') return r.fulfill({ json: {} });
      calls++;
      const picks = ids.map(card);
      if (slow) await p.waitForTimeout(450);
      await r.fulfill({ json: { history: picks.length ? 'ok' : 'none', picks, hero: picks[0], rows: [], taste: { styles: [] } } });
    });
    const notify = async () => { await p.evaluate(() => window.serverChanged()); await p.waitForTimeout(200); };
    await goto(p, 'home');
    const names = () => p.locator('#home-picks .lc-t').allTextContents();
    check(screen.name + ' Home: ranked shelf, Greek reason', (await names()).join() === 'Film 1,Film 2' && (await p.locator('#home-picks').allTextContents()).join().includes('Ίδιο δίλημμα 1'), p._errors.join());
    if (!await p.locator('#home-picks .x-tile a').count()) { await closePage(p); continue; }
    await p.locator('#home-picks .x-tile a').last().focus();
    ids = [2, 3]; await notify();
    check('feed replaces watched pick, keeps focus', (await names()).join() === 'Film 2,Film 3' && await p.evaluate(() => document.activeElement.hash?.endsWith('tt1000002')));
    const warm = calls; await p.waitForTimeout(300);
    check('no idle re-fetch', calls === warm);
    await p.evaluate(() => { location.hash = '#/explore'; }); await p.waitForTimeout(400);
    const hero = async () => (await p.locator('.x-hero h2').allTextContents()).join();
    check('Search 2.0 uses same hero', await hero() === 'Film 2', p._errors.join());
    if (!await hero()) { await closePage(p); continue; }
    await p.locator('#x-q').focus(); ids = [3]; await notify();
    check('Search 2.0 refreshes without stealing input', await hero() === 'Film 3' && await p.evaluate(() => document.activeElement.id === 'x-q'));
    await p.locator('.x-hero [data-rate]').click(); await p.locator('[data-v="dislike"]').click(); await p.waitForTimeout(300);
    check('feedback refreshes immediately', await hero() === 'Film 4');
    slow = true; ids = [5]; await notify(); slow = false; profileId = 'b'; ids = [6]; await notify(); await p.waitForTimeout(500);
    check('late result ignored for different profile with same name', await hero() === 'Film 6');
    ids = [7]; await p.evaluate(() => { const now = Date.now(); Date.now = () => now + 660000; window.appResume(); }); await p.waitForTimeout(300);
    check('catalog expiry on resume', await hero() === 'Film 7');
    await p.locator('[data-mood="ME"]').click(); await p.waitForTimeout(200); ids = [8]; await notify();
    check('personal ask is refreshed', (await p.locator('.lgrid .lc-t').allTextContents()).join() === 'Film 8');
    await p.locator('#x-q').fill('Film 8'); await p.locator('#x-q').press('Enter'); await p.waitForTimeout(200);
    ids = [9]; await notify();
    check('explicit query left alone', (await p.locator('.lgrid .lc-t').allTextContents()).join() === 'Film 8');
    slow = true;
    await p.locator('[data-clear]').click(); await p.waitForTimeout(180);
    slow = false; ids = [10]; await notify(); await p.waitForTimeout(600);
    check('event while initial ranking still loading', await hero() === 'Film 10', await hero());
    ids = []; await p.evaluate(() => { location.hash = '#/home'; }); await p.waitForTimeout(400);
    check('empty profile has no personalized shelf', !(await names()).length);
    check('clean layout and console', !p._errors.length && await p.evaluate(() => document.documentElement.scrollWidth <= innerWidth), p._errors.join());
    await closePage(p);
  }
}

async function testPeople(browser) {
  for (const screen of [TV, PHONE]) {
    const p = await openPage(browser, screen);
    const card = n => ({ title: `Film ${n}`, mediaType: 'movie', tmdbId: String(n), imdbId: `tt100000${n}`, year: 2020, overview: 'Story', why: { because: [], people: [], directors: ['Director Two'], genres: [] } });
    const actor = { id: 11, name: 'Actor One', photo: null, titles: ['Film 8', 'Film 9'], kept: false }, director = { id: 22, name: 'Director Two', photo: null, titles: ['Film 7', 'Film 6'], kept: false };
    let people = [], sent = null, saved = null;
    await p.route('**/api/server/status', r => r.fulfill({ json: { signedIn: true, profileId: 'a', profile: 'x' } }));
    await p.route('**/api/explore/**', r => {
      const op = new URL(r.request().url()).pathname.split('/').pop();
      if (op === 'options') return r.fulfill({ json: { enabled: true, genres: [{ id: 'crime' }], themes: [], shelves: [], providers: [], ai: true, people } });
      if (op === 'people') { saved = r.request().postDataJSON(); people = saved.on ? [saved] : []; return r.fulfill({ json: { on: saved.on } }); }
      if (op === 'search') { sent = r.request().postDataJSON().filters; return r.fulfill({ json: { results: [card(3)], nextPage: null } }); }
      if (op === 'suggest') return r.fulfill({ json: { chips: [], titles: [], people: [{ ...director, role: 'Directing', known: ['Film 7'] }] } });
      const mark = x => ({ ...x, kept: people.some(k => k.id === x.id) });
      return r.fulfill({ json: { history: 'ok', picks: [card(1)], hero: card(1), rows: [{ id: 'a', kind: 'movies', subject: '', items: [card(2)] }, { id: 'b', kind: 'director', subject: 'Director Two', items: [card(4)] }], taste: { styles: [{ kind: 'genre', id: 'crime', titles: 3, people: [] }], actors: [mark(actor)], directors: [mark(director)] } } });
    });
    await goto(p, 'explore'); await p.waitForTimeout(400);
    const has = sel => p.locator(sel).count();
    check(screen.name + ' Search 2.0: filters start folded', await p.locator('#x-chips').isHidden() && await p.locator('.x-hero h2').textContent() === 'Film 1', p._errors.join());
    check('director reason is shown', (await p.locator('.x-reason').textContent()).includes('Director Two'));
    await p.locator('[data-filters]').click();
    check('filters unfold and take focus', await p.locator('#x-chips').isVisible() && await p.evaluate(() => Boolean(document.activeElement.closest('#x-chips'))));
    await p.locator('[data-filters]').click();
    await p.locator('[data-role="director"]').click();
    check('directors tab', await has('[data-person="director:22"]') === 1 && await has('[data-person="actor:11"]') === 0 && await p.evaluate(() => document.activeElement.dataset.role === 'director'));
    await p.locator('[data-person="director:22"]').click(); await p.locator('#sheet [data-do="keep"]').click(); await p.waitForTimeout(400);
    check('favourite is saved and marked', saved?.id === 22 && saved.role === 'director' && saved.on === true && await has('.x-actor.on[data-person="director:22"]') === 1, JSON.stringify(saved));
    await p.locator('[data-person="director:22"]').click(); await p.locator('#sheet [data-do="show"]').click(); await p.waitForTimeout(400);
    check('unwatched titles by director', sent?.directors?.[0]?.id === 22 && !sent.people.length && sent.unseen === true && await has('[data-drop="d22"]') === 1, JSON.stringify(sent));
    check('first result has focus', await p.evaluate(() => Boolean(document.activeElement.closest('.x-tile'))));
    await p.locator('[data-drop="d22"]').click(); await p.waitForTimeout(300);
    check('removing the director returns home', await has('.x-hero') === 1);
    await p.locator('#x-q').fill('Direc'); await p.waitForTimeout(600);
    await p.locator('#x-suggest [data-kind="person"]').click();
    check('a suggested person opens the same choices', await has('#sheet [data-do]') === 3);
    await p.locator('#sheet [data-do="films"]').click(); await p.waitForTimeout(500);
    check('filmography opens', (await p.evaluate(() => location.hash)) === '#/person/22');
    await goto(p, 'explore'); await p.waitForTimeout(400);
    check('people page: clean layout and console', !p._errors.length && await p.evaluate(() => document.documentElement.scrollWidth <= innerWidth), p._errors.join());
    if (process.env.SHOTS) await p.screenshot({ path: `${process.env.SHOTS}/people-${screen.name.replace(/\W/g, '')}.png`, fullPage: true });
    await closePage(p);
  }
}

async function testSpotlight(browser) {
  for (const screen of [TV, PHONE]) {
    const p = await openPage(browser, screen);
    const art = n => 'data:image/svg+xml,' + encodeURIComponent(`<svg xmlns="http://www.w3.org/2000/svg" width="16" height="9"><rect width="16" height="9" fill="hsl(${n * 50} 60% 40%)"/></svg>`);
    const card = (n, genres = ['drama'], mediaType = 'movie') => ({ title: `Film ${n}`, mediaType, tmdbId: String(n), imdbId: `tt100000${n}`, year: 2020, background: art(n), voteAverage: 7.5, overview: 'Story', genres, why: { note: `Reason ${n}` } });
    let gone = 0, opened = '';
    p.on('request', r => { if (r.url().includes('/api/title/')) opened = new URL(r.url()).pathname; });
    await p.route('**/api/server/status', r => r.fulfill({ json: { signedIn: true, profileId: 'a', profile: 'x' } }));
    await p.route('**/api/explore/**', r => {
      const op = new URL(r.request().url()).pathname.split('/').pop();
      if (op === 'options') return r.fulfill({ json: { enabled: true, genres: [], themes: [], shelves: [], providers: [], ai: true, people: [] } });
      if (op === 'feedback') { gone = Number(r.request().postDataJSON().tmdbId); return r.fulfill({ json: {} }); }
      const picks = [1, 2, 3].filter(n => n !== gone).map(n => card(n));
      return r.fulfill({ json: { history: 'ok', picks, hero: picks[0], rows: [{ id: 'a', kind: 'movies', subject: '', items: [card(7, ['comedy']), card(8, ['thriller']), card(9, ['drama'], 'series')] }], taste: { styles: [] } } });
    });
    await goto(p, 'explore'); await p.waitForTimeout(400);
    const hero = () => p.locator('.x-hero h2').textContent(), at = () => p.evaluate(() => document.activeElement.dataset.spot || '');
    check(screen.name + ' spotlight: best suggestion first, no repeats', await hero() === 'Film 1' && (await p.locator('.x-spot span').allTextContents()).join() === 'Film 1,Film 2,Film 3,Film 7,Film 8,Film 9', p._errors.join());
    check('moods use fitting artwork', await p.locator('[data-mood="LIGHT"] img').getAttribute('src') === art(7) && await p.locator('[data-mood="TENSE"] img').getAttribute('src') === art(8) && await p.locator('[data-mood="BINGE"] img').getAttribute('src') === art(9));
    if (screen.tv) {
      await p.locator('.x-hero .btn.white').focus();
      await p.keyboard.press('ArrowDown'); await p.keyboard.press('ArrowRight'); await p.waitForTimeout(700);
      check('remote: moving along the strip changes the title and keeps focus', await hero() === 'Film 2' && await at() === 'movie:2', `${await hero()} ${await at()}`);
      check('one artwork remains after the change', await p.locator('.x-hero > img').count() === 1 && await p.locator('.x-hero > img').getAttribute('src') === art(2));
      await p.evaluate(() => window.serverChanged()); await p.waitForTimeout(300);
      check('a refresh keeps the chosen title', await hero() === 'Film 2' && await at() === 'movie:2');
      await p.keyboard.press('ArrowDown');
      check('remote: Down reaches the moods', await p.evaluate(() => Boolean(document.activeElement.dataset.mood)));
      await p.locator('[data-spot="movie:2"]').focus(); await p.locator('.x-hero [data-rate]').click(); await p.locator('[data-v="dislike"]').click(); await p.waitForTimeout(400);
      check('a rejected title leaves the strip', await hero() === 'Film 1' && await p.locator('[data-spot="movie:2"]').count() === 0);
      await p.locator('[data-spot="movie:3"]').focus(); await p.keyboard.press('Enter'); await p.waitForTimeout(300);
    } else {
      await p.locator('[data-spot="movie:3"]').click(); await p.waitForTimeout(800);
      check('first tap only shows the title', await hero() === 'Film 3' && await p.evaluate(() => location.hash) === '#/explore');
      check('no horizontal overflow', await p.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
      await p.locator('[data-spot="movie:3"]').click(); await p.waitForTimeout(300);
    }
    check('choosing it again opens its actions', await p.locator('#sheet .title-actions').isVisible() && opened === '/api/title/movie/tt1000003' && !p._errors.length, `${opened} ${p._errors.join()}`);
    await closePage(p);
  }
}

async function testPlaybackReturn(browser) {
  console.log('\n== Returning from playback: right page, no visible refresh ==');
  const json = (body) => ({ contentType: 'application/json', body: JSON.stringify(body) });
  const hash = (p) => p.evaluate(() => location.hash);
  const open = async () => {
    const p = await openPage(browser, TV);
    await p.addInitScript(() => {
      window.__plays = [];
      for (const k of ['play', 'playOnline', 'choosePlayer']) window.Android[k] = (...a) => window.__plays.push([k, ...a]);
    });
    return p;
  };
  const watch = (p) => p.evaluate(() => {
    window.__rebuilds = 0;
    const big = '#app, #home-feature, #home-continue, #home-watchlist, #home-rows, #discover-results, #libbody';
    new MutationObserver((list) => { window.__rebuilds += list.filter((m) => m.removedNodes.length && m.target.matches(big)).length; })
      .observe(document.querySelector('#app'), { childList: true, subtree: true });
  });
  for (const page of ['home', 'discover', 'library', 'title/movie/tt1000001', 'title/series/tt1000003']) {
    const p = await open();
    await goto(p, page, 1200);
    await watch(p);
    await playerClosed(p);
    const n = await p.evaluate(() => window.__rebuilds);
    check(`${page}: nothing is rebuilt when the data is the same`, n === 0 && !p._errors.length, `${n} rebuilds ${p._errors.join('|')}`);
    await closePage(p);
  }

  // Real changes must still show.
  let p = await open();
  await goto(p, 'home', 1200);
  await p.route('**/api/continue', (r) => r.fulfill(json({ items: [{ id: 'tt1000001', type: 'movie', name: 'Changed title', poster: '', label: '5 min left', pct: 90 }] })));
  await watch(p); await playerClosed(p);
  let info = await p.evaluate(() => ({ n: window.__rebuilds, text: document.querySelector('#home-continue').innerText }));
  check('home: new Continue watching data shows, with one rebuild', info.n === 1 && info.text.includes('5 min left'), JSON.stringify(info));
  await closePage(p);

  p = await open();
  await goto(p, 'title/movie/tt1000001', 1200);
  const movie = await (await fetch(BASE + '/api/title/movie/tt1000001')).json();
  await p.route('**/api/title/movie/tt1000001', (r) => r.fulfill(json({ ...movie, description: 'Changed description' })));
  await watch(p); await playerClosed(p);
  info = await p.evaluate(() => ({ n: window.__rebuilds, text: document.querySelector('.desc')?.innerText }));
  check('title: changed data shows, with one rebuild', info.n === 1 && info.text === 'Changed description', JSON.stringify(info));
  await closePage(p);

  // My Library after watching: the watched card and Continue watching change, the other posters and the focus stay.
  p = await open();
  await goto(p, 'library', 1200);
  const lib = await (await fetch(BASE + '/api/account-library')).json();
  const seen = lib.items.find((m) => m.type === 'movie' && m.status === 'progress');
  await p.route('**/api/account-library*', (r) => r.fulfill(json({ ...lib, items: lib.items.map((m) => (m === seen ? { ...m, pct: 77 } : m)) })));
  await p.evaluate((id) => {
    const cards = [...document.querySelectorAll('.lgrid .lcard')];
    cards.forEach((c) => { c.kept = true; });
    cards.find((c) => c.dataset.lib === id).focus();
  }, seen.id);
  await watch(p); await playerClosed(p);
  info = await p.evaluate((id) => {
    const cards = [...document.querySelectorAll('.lgrid .lcard')];
    return { replaced: cards.filter((c) => !c.kept).map((c) => c.dataset.lib), text: cards.find((c) => c.dataset.lib === id).innerText,
      shelf: document.querySelector('#libbody .rowline')?.innerText || '', focus: document.activeElement.dataset.lib };
  }, seen.id);
  check('library: only the watched title is redrawn, focus stays', info.replaced.join() === seen.id && info.text.includes('77%') && info.shelf.includes('77%') && info.focus === seen.id && !p._errors.length, JSON.stringify(info) + p._errors.join('|'));
  await p.click('[data-f="watched"]'); await p.waitForTimeout(200);
  check('library: filters still work after the update', await p.evaluate(() => document.querySelector('[data-f="watched"]').getAttribute('aria-pressed') === 'true'));
  await closePage(p);

  // Every way to start a video leaves its title page behind the player.
  const starts = [
    ['launch link, movie', 'launch/movie/tt1000001', null, '#/title/movie/tt1000001'],
    ['launch link, episode', 'launch/series/tt1000003:1:2', null, '#/title/series/tt1000003'],
    ['play route', 'play/tt1000003:1:2', null, '#/title/series/tt1000003'],
    ['downloaded movie from Home', 'home', () => playDirect('movie', 'tt1000001', true), '#/title/movie/tt1000001'],
    ['local file, movie', 'local', () => (window.playLocalFile || playLocal)('0123456789', 'a.mkv'), '#/title/movie/tt1000001'],
  ];
  for (const [name, from, start, want] of starts) {
    p = await open();
    await p.route('**/api/local/play', (r) => r.fulfill(json({ id: 'tt1000001', cid: 'c1', type: 'movie' })));
    await goto(p, from, 1600);
    if (start) { await p.evaluate(start); await p.waitForTimeout(600); }
    await playerClosed(p);
    const at = await hash(p);
    check(`${name}: exit lands on the title page`, at === want && !p._errors.length, `${at} ${p._errors.join('|')}`);
    await closePage(p);
  }

  // Back after playing from a title page must leave it in one press.
  p = await open();
  await goto(p, 'home', 900);
  await p.evaluate(() => { location.hash = '#/title/movie/tt1000001'; }); await p.waitForTimeout(700);
  await p.evaluate(() => { location.hash = '#/play/tt1000001'; }); await p.waitForTimeout(700);
  await playerClosed(p);
  const landed = await hash(p), plays = await p.evaluate(() => window.__plays.length);
  await p.evaluate(() => window.appBack()); await p.waitForTimeout(600);
  check('title page > play > exit > Back: title page, then Home', landed === '#/title/movie/tt1000001' && plays === 1 && await hash(p) === '#/home', `${landed} plays ${plays} then ${await hash(p)}`);
  await closePage(p);
}

(async () => {
  const server = spawn(process.execPath, [path.join(__dirname, 'server.js'), WEB, String(PORT)], { stdio: 'ignore' });
  const stop = () => { try { server.kill(); } catch (e) { /* gone */ } };
  process.on('exit', stop); process.on('SIGINT', () => { stop(); process.exit(1); });
  try {
    await waitServer();
    const browser = await chromium.launch({ headless: true, ...(CHROME ? { executablePath: CHROME } : {}) });
    try {
      await testPicks(browser); await testPeople(browser); await testSpotlight(browser);
      if (!process.env.UI_PICKS_ONLY) {
        await testGlass(browser);
        await testScreenSaver(browser);
        await testSettingsControls(browser);
        await testRail(browser);
        await testDrawer(browser);
        await testColumnsAndZoom(browser);
        await testGreekAndRemote(browser);
        await testPageSmoke(browser);
        await testPlaybackReturn(browser);
      }
    } finally { await browser.close(); }
  } finally { stop(); }
  console.log(`\n${failures ? 'FAILED' : 'ALL PASSED'}: ${passes} passed, ${failures} failed`);
  process.exit(failures ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(1); });
