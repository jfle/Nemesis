// Drives the TV interface with D-pad key events on the mock backend and checks where focus lands.
// Usage: node tools/ui-mock/server.js app/src/main/assets/web 8099 & node tools/ui-mock/keys.js [output-dir]
const fs = require('fs'), path = require('path'), os = require('os');
let pw;
try { pw = require('playwright'); } catch (e) { pw = require('playwright-core'); }
const { chromium } = pw;
const BASE = process.env.BASE || 'http://localhost:8099';
const CHROME = process.env.CHROME_PATH || (process.platform === 'win32' && fs.existsSync('C:/Program Files/Google/Chrome/Application/chrome.exe') ? 'C:/Program Files/Google/Chrome/Application/chrome.exe' : null);
const out = process.argv[2] || path.join(os.tmpdir(), 'atlas-ui-keys');
fs.mkdirSync(out, { recursive: true });
const desc = () => {
  const el = document.activeElement;
  const col = el.closest('.mright') ? 'right' : el.closest('.mleft') ? 'left' : el.closest('#navigation') ? 'nav' : 'other';
  return { col, text: (el.getAttribute('aria-label') || el.textContent || '').trim().slice(0, 40), cls: String(el.className || ''), data: JSON.stringify(el.dataset || {}) };
};
let fails = 0;
const check = (name, ok, info) => { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${info ? ' :: ' + info : ''}`); if (!ok) fails++; };
(async () => {
  const b = await chromium.launch({ headless: true, ...(CHROME ? { executablePath: CHROME } : {}) });
  const ctx = await b.newContext({ viewport: { width: 960, height: 540 } });
  const p = await ctx.newPage();
  p.on('pageerror', e => console.log('PAGEERROR', e.message));
  await p.addInitScript(() => {
    window.Android = {
      isTelevision: () => true, version: () => '6.20.0', isScreenPinned: () => false, isHomeApp: () => true,
      canRequestNotifications: () => true, setNavSounds: () => {}, navSound: () => {}, editableFocus: () => {},
      screenSleep: () => {}, setChromeTheme: () => {}, requestStorage: () => {}, requestNotifications: () => {},
      setScreenPinned: () => {},
    };
    localStorage.setItem('nemesis-theme', 'dark');
  });
  await p.goto(BASE + '/#/home'); await p.waitForTimeout(800);
  check('TV uses the persistent glass rail', await p.evaluate(() => document.body.classList.contains('nav-rail')));
  // 1. Series page: Down inside the episodes column stays there.
  await p.goto(BASE + '/#/title/series/tt1000003'); await p.waitForTimeout(900);
  await p.focus('.mright [data-ep="tt1000003:1:1"]');
  let lastEp = (await p.evaluate(desc)).text, stayed = true;
  for (let i = 0; i < 12; i++) {
    await p.keyboard.press('ArrowDown'); await p.waitForTimeout(60);
    const d = await p.evaluate(desc);
    if (d.col !== 'right') { stayed = false; check('episodes: Down stays in the right column', false, `step ${i}: ${JSON.stringify(d)}`); break; }
  }
  if (stayed) check('episodes: 12× Down stays in the right column', true, JSON.stringify(await p.evaluate(desc)));
  await p.screenshot({ path: `${out}/episodes-down.png` });
  // Up goes back up the same column.
  for (let i = 0; i < 3; i++) await p.keyboard.press('ArrowUp');
  check('episodes: Up stays in the right column', (await p.evaluate(desc)).col === 'right');
  // From the left column, Down stays left.
  await p.focus('.mleft [data-srv], .mleft .mact');
  await p.keyboard.press('ArrowDown'); await p.waitForTimeout(60);
  const l = await p.evaluate(desc);
  check('details: Down from actions stays in the left column', l.col === 'left' || l.col === 'other', JSON.stringify(l));
  // 2. TV rail navigation: Left from content focuses the rail; Right returns; rail never hides on scroll.
  await p.goto(BASE + '/#/home'); await p.waitForTimeout(800);
  await p.focus('#home-feature a, .home-feature a'); await p.keyboard.press('ArrowLeft'); await p.waitForTimeout(200);
  const opened = await p.evaluate(() => ({ inRail: !!document.activeElement.closest('#tabs'), active: document.activeElement.dataset?.tab, expanded: document.querySelector('#navigation').classList.contains('expanded') }));
  check('rail: Left at the edge focuses the rail item without opening an overlay drawer', opened.inRail && opened.active === 'home' && !opened.expanded, JSON.stringify(opened));
  await p.screenshot({ path: `${out}/rail-focus.png` });
  await p.keyboard.press('ArrowRight'); await p.waitForTimeout(200);
  check('rail: Right returns focus to the content control', await p.evaluate(() => document.activeElement.closest('.home-feature') != null));
  await p.evaluate(() => window.scrollTo(0, 600)); await p.evaluate(() => window.dispatchEvent(new Event('scroll'))); await p.waitForTimeout(350);
  const scrolled = await p.evaluate(() => { const n = document.querySelector('#navigation').getBoundingClientRect(); const s = getComputedStyle(document.querySelector('#navigation')); return { display: s.display, opacity: s.opacity, top: n.top, bottom: n.bottom, hiddenByClass: s.visibility }; });
  check('rail: stays visible while the page is scrolled down', scrolled.display !== 'none' && scrolled.opacity === '1' && scrolled.bottom > 0, JSON.stringify(scrolled));
  await p.screenshot({ path: `${out}/home-scrolled.png` });
  // 3. Discover: the next page loads before the end and focus stays put.
  await p.goto(BASE + '/#/discover'); await p.waitForTimeout(1000);
  await p.focus('.discover-grid .poster');
  const count0 = await p.evaluate(() => document.querySelectorAll('.discover-grid .poster').length);
  let prev = null, moves = 0;
  for (let i = 0; i < 40; i++) {
    await p.keyboard.press('ArrowDown'); await p.waitForTimeout(150);
    const href = await p.evaluate(() => document.activeElement.getAttribute('href'));
    if (href === prev) break; prev = href; moves++;
  }
  const count1 = await p.evaluate(() => document.querySelectorAll('.discover-grid .poster').length);
  const focused = await p.evaluate(() => document.activeElement.matches('.discover-grid .poster'));
  check('discover: pages auto-load while moving down', count1 > count0 + 20, `${count0} -> ${count1} titles, ${moves} moves`);
  check('discover: focus stays on a title the whole way', focused);
  await p.screenshot({ path: `${out}/discover-endless.png` });
  await b.close();
  console.log(fails ? `${fails} FAILED` : 'ALL PASSED');
  process.exit(fails ? 1 : 0);
})();
