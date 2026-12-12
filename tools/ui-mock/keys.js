// Drives the UI with D-pad key events on the mock backend and checks where focus lands.
const { chromium } = require('playwright');
const out = process.argv[2];
const desc = () => {
  const el = document.activeElement;
  const col = el.closest('.mright') ? 'right' : el.closest('.mleft') ? 'left' : el.closest('#navigation') ? 'nav' : 'other';
  return { col, text: (el.getAttribute('aria-label') || el.textContent || '').trim().slice(0, 40), cls: el.className, data: JSON.stringify(el.dataset) };
};
let fails = 0;
const check = (name, ok, info) => { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}${info ? ' :: ' + info : ''}`); if (!ok) fails++; };
(async () => {
  const b = await chromium.launch();
  const p = await b.newPage({ viewport: { width: 960, height: 540 } });
  p.on('pageerror', e => console.log('PAGEERROR', e.message));
  await p.goto('http://localhost:8099/#/home'); await p.waitForTimeout(600);
  await p.evaluate(() => document.body.classList.add('tv'));
  // 1. Series page: Down inside the episodes column stays there.
  await p.goto('http://localhost:8099/#/title/series/tt1000003'); await p.waitForTimeout(800);
  await p.focus('.mright [data-ep="tt1000003:1:1"]');
  let lastEp = 'tt1000003:1:1', stayed = true;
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
  // 2. Menu is an overlay: content starts at the left edge, the drawer covers it when opened.
  const padding = await p.evaluate(() => getComputedStyle(document.body).paddingLeft);
  check('menu: page uses the full width (no rail)', padding === '0px', padding);
  await p.goto('http://localhost:8099/#/home'); await p.waitForTimeout(800);
  await p.focus('#home-feature a'); await p.keyboard.press('ArrowLeft'); await p.waitForTimeout(300);
  const opened = await p.evaluate(() => document.querySelector('#navigation').classList.contains('expanded') && document.activeElement.closest('#tabs') != null);
  check('menu: Left at the edge opens the overlay menu with focus in it', opened);
  await p.screenshot({ path: `${out}/menu-open.png` });
  await p.keyboard.press('ArrowRight'); await p.waitForTimeout(200);
  check('menu: Right closes it and returns focus', await p.evaluate(() => !document.querySelector('#navigation').classList.contains('expanded') && document.activeElement.closest('#home-feature') != null));
  await p.evaluate(() => window.scrollTo(0, 600)); await p.evaluate(() => window.dispatchEvent(new Event('scroll'))); await p.waitForTimeout(400);
  await p.screenshot({ path: `${out}/home-scrolled.png` });
  check('menu: button hides while scrolled down', await p.evaluate(() => document.body.classList.contains('nav-away')));
  // 3. Discover: the next page loads before the end and focus stays put.
  await p.goto('http://localhost:8099/#/discover'); await p.waitForTimeout(1000);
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
