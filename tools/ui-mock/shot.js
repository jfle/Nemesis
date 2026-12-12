const { chromium } = require('playwright');
const [,, out, sizes, ...hashes] = process.argv;
const S = { tv: [960, 540], wide: [1920, 1080], phone: [412, 915] };
(async () => {
  const b = await chromium.launch();
  for (const name of sizes.split(',')) {
    const [w, h] = S[name];
    const p = await b.newPage({ viewport: { width: w, height: h }, deviceScaleFactor: 1 });
    p.on('pageerror', e => console.log('PAGEERROR', name, e.message));
    for (const raw of hashes) {
      const [hash, action] = raw.split('|');
      await p.goto('http://localhost:8099/#' + hash); await p.waitForTimeout(700);
      if (name === 'tv') await p.evaluate(() => document.body.classList.add('tv'));
      if (action?.startsWith('click:')) { await p.click(action.slice(6)); await p.waitForTimeout(500); }
      if (action?.startsWith('focus:')) { await p.focus(action.slice(6)); await p.keyboard.press('Shift'); await p.waitForTimeout(500); }
      if (action === 'light') { await p.evaluate(() => { localStorage.setItem('nemesis-theme', 'light'); applyTheme(); }); await p.waitForTimeout(300); }
      await p.screenshot({ path: `${out}/${name}-${raw.replace(/\W+/g, '_')}.png` });
      await p.evaluate(() => localStorage.removeItem('nemesis-theme'));
    }
    await p.close();
  }
  await b.close();
})();
