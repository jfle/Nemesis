'use strict';
// Pure unit tests for the liquid glass material. Run: node --test tools/ui-mock/glass.test.js
const test = require('node:test');
const assert = require('node:assert/strict');
const G = require('../../app/src/main/assets/web/glass.js');

const close = (actual, expected, eps = 1e-6) => assert.ok(Math.abs(actual - expected) <= eps, `${actual} != ${expected}`);

test('defaults and normalisation', () => {
  assert.equal(G.COLOR_DEFAULT, '#232646');
  assert.equal(G.TRANSPARENCY_DEFAULT, 38);
  assert.equal(G.normalizeColor('bad'), G.COLOR_DEFAULT);
  assert.equal(G.normalizeColor('#0c2d3e'), '#0C2D3E');
  assert.equal(G.normalizeTransparency(-10), 0);
  assert.equal(G.normalizeTransparency(120), 100);
  assert.equal(G.normalizeTransparency('38'), 38);
  assert.equal(G.normalizeTransparency('nope'), 38);
  assert.deepEqual(G.hexToRgb('#232646'), [35, 38, 70]);
  assert.deepEqual(G.mixRgb([0, 0, 0], [255, 255, 255], 0.5), [128, 128, 128]);
  assert.deepEqual(G.darkenRgb([100, 50, 20], 0.5), [50, 25, 10]);
});

test('0 % transparency is solid for overlays and chrome in both themes', () => {
  for (const light of [false, true]) {
    const a = G.alphaLayers(0, light);
    assert.equal(a.overlayTop, 1);
    assert.equal(a.overlayMid, 1);
    assert.equal(a.overlayBottom, 1);
    assert.equal(a.chromeTop, 1);
    assert.equal(a.chromeBottom, 1);
    assert.ok(a.card >= 0.84, 'content cards are near-opaque at 0 %');
  }
});

test('each family scales monotonically with transparency', () => {
  const keys = ['overlayTop', 'overlayMid', 'overlayBottom', 'chromeTop', 'chromeBottom', 'card', 'cardLow', 'field', 'control', 'controlHover', 'strong'];
  for (const light of [false, true]) {
    let previous = G.alphaLayers(0, light);
    for (let t = 5; t <= 100; t += 5) {
      const next = G.alphaLayers(t, light);
      for (const k of keys) {
        assert.ok(next[k] <= previous[k], `${light ? 'light' : 'dark'} ${k} at ${t}% must not increase over ${t - 5}%`);
        assert.ok(next[k] >= 0 && next[k] <= 1, `${k} stays in range`);
      }
      previous = next;
    }
    const a0 = G.alphaLayers(0, light), a38 = G.alphaLayers(38, light), a70 = G.alphaLayers(70, light);
    for (const k of keys) {
      assert.ok(a0[k] > a38[k] && a38[k] > a70[k], `${light ? 'light' : 'dark'} ${k} responds across 0/38/70`);
    }
  }
});

test('dark endpoint layers at 0 / 38 / 70 match the design contract', () => {
  const at0 = G.alphaLayers(0, false);
  close(at0.card, 0.845);
  const at38 = G.alphaLayers(38, false);
  close(at38.base, 0.62);
  close(at38.overlayTop, 0.62 - 0.06 * 0.38);   // 0.5972
  close(at38.overlayMid, 0.62);
  close(at38.overlayBottom, 0.62 + 0.08 * 0.38); // 0.6504
  close(at38.chromeTop, 0.62 - 0.04 * 0.38);     // 0.6048
  close(at38.chromeBottom, 0.62 + 0.01 * 0.38);  // 0.6238
  close(at38.card, 0.045 + 0.80 * Math.pow(0.62, 2.2)); // 0.324...
  const at70 = G.alphaLayers(70, false);
  close(at70.base, 0.30);
  close(at70.overlayTop, 0.30 - 0.06 * 0.70);    // 0.258
  close(at70.overlayMid, 0.30);
  close(at70.overlayBottom, 0.30 + 0.08 * 0.70); // 0.356
  close(at70.chromeTop, 0.30 - 0.04 * 0.70);     // 0.272
  close(at70.chromeBottom, 0.30 + 0.01 * 0.70);  // 0.307
  close(at70.card, 0.045 + 0.80 * Math.pow(0.30, 2.2)); // 0.101...
  close(at38.control, at38.card + 0.10 * (1 - at38.card));
});

test('100 % leaves no menu or bar surface, while content keeps a faint body', () => {
  for (const light of [false, true]) {
    const a = G.alphaLayers(100, light);
    for (const k of ['overlayTop', 'overlayMid', 'overlayBottom', 'chromeTop', 'chromeBottom']) assert.equal(a[k], 0, k);
    assert.ok(a.card >= 0.045 && a.control > 0.1);
  }
  close(G.alphaLayers(85, false).overlayMid, 0.15);
  assert.deepEqual(G.darkGlassTint([173, 153, 168], 100), [173, 153, 168]);
  assert.match(G.tokens({ glassTransparency: 100 }, {}).vars['--lg-overlay-mid'], /,0\.000\)$/);
});

test('light theme cards respond to transparency (regression for fixed 0.16 alpha)', () => {
  const a0 = G.alphaLayers(0, true);
  const a38 = G.alphaLayers(38, true);
  const a70 = G.alphaLayers(70, true);
  close(a0.card, 0.90);
  close(a38.base, 0.74);
  close(a38.overlayMid, 0.74);
  close(a38.overlayTop, 0.74 - 0.06 * 0.26);
  close(a38.overlayBottom, 0.74 + 0.08 * 0.26);
  close(a38.card, 0.20 + 0.70 * Math.pow(0.74, 2.2));
  close(a70.base, 0.42);
  close(a70.card, 0.20 + 0.70 * Math.pow(0.42, 2.2));
  assert.ok(a38.card > 0.5, 'light default cards are clearly visible');
  assert.ok(a38.card - a70.card > 0.2, 'slider changes light cards substantially');
  assert.ok(a0.card - a38.card > 0.25, 'slider changes light cards substantially');
});

test('tokens produce the canonical variables and legacy aliases', () => {
  const dark = G.tokens({ glassColor: '#232646', glassTransparency: 38 }, { light: false });
  assert.equal(dark.vars['--glass-menu-top'], dark.vars['--lg-overlay-top']);
  assert.equal(dark.vars['--glass-menu-mid'], dark.vars['--lg-overlay-mid']);
  assert.equal(dark.vars['--glass-menu-bottom'], dark.vars['--lg-overlay-bottom']);
  assert.equal(dark.vars['--glass-bar-top'], dark.vars['--lg-chrome-top']);
  assert.equal(dark.vars['--glass-bar-bottom'], dark.vars['--lg-chrome-bottom']);
  assert.equal(dark.vars['--glass-card'], dark.vars['--lg-card']);
  assert.equal(dark.vars['--glass-card-low'], dark.vars['--lg-card-low']);
  assert.equal(dark.vars['--glass'], dark.vars['--lg-control']);
  assert.equal(dark.vars['--glass-2'], dark.vars['--lg-control-hover']);
  assert.equal(dark.vars['--glass-3'], dark.vars['--lg-strong']);
  assert.equal(dark.vars['--glass-hover'], dark.vars['--lg-control-hover']);
  for (const [key, value] of Object.entries(dark.vars)) {
    assert.match(value, /^rgba\(\d+,\d+,\d+,[01]\.\d{3}\)$/, `${key} is a CSS rgba`);
  }
  assert.match(dark.vars['--lg-overlay-top'], /^rgba\(35,38,70,0\.597\)$/);
  assert.match(dark.vars['--lg-overlay-bottom'], /^rgba\(19,21,39,0\.650\)$/);
  assert.match(dark.vars['--lg-overlay-mid'], /^rgba\(35,38,70,0\.620\)$/);
  assert.match(dark.vars['--lg-chrome-top'], /^rgba\(35,38,70,0\.605\)$/);
  assert.match(dark.vars['--lg-chrome-bottom'], /^rgba\(20,22,41,0\.624\)$/);
  assert.match(dark.vars['--lg-card'], /^rgba\(66,68,96,0\.\d{3}\)$/);
});

test('colour and theme change tints without breaking opacity', () => {
  const ocean = G.tokens({ color: '#0c2d3e', transparency: 38 }, {});
  assert.equal(ocean.color, '#0C2D3E');
  assert.match(ocean.vars['--lg-overlay-mid'], /^rgba\(12,45,62,0\.620\)$/);
  assert.ok(ocean.alphas.card === G.alphaLayers(38, false).card);

  const light = G.tokens({ color: '#232646', transparency: 38 }, { light: true });
  assert.equal(light.light, true);
  const rgb = light.vars['--lg-overlay-mid'].match(/rgba\((\d+),(\d+),(\d+),/).slice(1).map(Number);
  assert.ok(rgb.every((v) => v > 180), 'light tint is white-mixed');
  assert.match(light.vars['--lg-overlay-mid'], /,0\.740\)$/);
  assert.ok(light.alphas.card > G.alphaLayers(38, false).card);
});

test('defaults are used when settings are missing', () => {
  assert.deepEqual(G.tokens({}, {}).vars, G.tokens({ color: '#232646', transparency: 38 }, { light: false }).vars);
  assert.deepEqual(G.tokens(undefined, undefined).vars, G.tokens({ color: '#232646', transparency: 38 }, { light: false }).vars);
});

test('dark theme normalises a light custom tint when glass is solid, but keeps it when transparent', () => {
  const raw = [173, 153, 168]; // #AD99A8, a real custom colour
  const rgbOf = (vars, key) => vars[key].match(/\d+/g).slice(0, 3).map(Number);
  const at = (t) => G.tokens({ color: '#AD99A8', transparency: t }, { light: false }).vars;
  const rawLum = G.relativeLuminance(raw);
  assert.ok(rawLum > 0.3, 'test colour is genuinely light');
  assert.deepEqual(rgbOf(at(70), '--lg-overlay-mid'), raw, '70 % glass keeps the chosen light tint');
  const solid = rgbOf(at(0), '--lg-overlay-mid');
  const solidLum = G.relativeLuminance(solid);
  assert.ok(solidLum <= 0.065, `0 % solid tint luminance ${solidLum} keeps text readable`);
  assert.ok(solid[0] < raw[0] && solid[1] < raw[1] && solid[2] < raw[2], 'solid surface is darker than the raw light tint');
  assert.ok(solid[0] >= solid[1] && solid[2] >= solid[1], 'rose hue ordering is preserved');
  const mid = rgbOf(at(38), '--lg-overlay-mid');
  assert.ok(G.relativeLuminance(mid) < rawLum && G.relativeLuminance(mid) > solidLum, '38 % sits between solid and 70 %');
  // Dark default colours are already dark enough and must never change.
  assert.deepEqual(G.hexToRgb('#232646'), [35, 38, 70]);
  assert.equal(G.darkGlassTint([35, 38, 70], 0)[0], 35);
  // Light theme keeps its white-mixed tint (dark ink there).
  const light = G.tokens({ color: '#AD99A8', transparency: 0 }, { light: true }).vars['--lg-overlay-mid'].match(/\d+/g).slice(0, 3).map(Number);
  assert.ok(light.every((v) => v > 180));
});
