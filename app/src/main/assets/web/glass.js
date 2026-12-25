/*
 * AtlasMedia Player 6.20 — liquid glass material tokens.
 *
 * One pure source of truth for the web interface; GlassMaterial.kt mirrors the same formulas for native
 * player surfaces and dialogs. Every translucent layer is derived from the user's two Settings values:
 *   transparency: 0 (solid) .. 100 (fully clear)
 *   color:        #RRGGBB tint
 *
 * Surfaces are split into three families so they stay recognisably related at every setting:
 *   overlay  menus, sheets, drawer, toast, native player dialogs     (3 stops: top / middle / bottom)
 *   chrome   header, navigation rail, tabs bar, floating pills       (2 stops: top / bottom)
 *   content  settings cards, fields, controls, tiles                 (single tint + code-derived alpha)
 * 0 % is fully solid for overlays and chrome; content is near-opaque. 100 % is fully clear for overlays and
 * chrome (they fade to nothing above 70 %); content keeps a readable floor. Light theme uses a white-mixed tint and higher content opacity.
 * Content layers are lifted from card alpha toward 1 (card + extra * (1 - card)) so they never plateau.
 */
(function (root, factory) {
  if (typeof module === 'object' && module.exports) module.exports = factory();
  else root.AtlasGlass = factory();
})(typeof globalThis !== 'undefined' ? globalThis : this, function () {
  'use strict';

  const COLOR_DEFAULT = '#232646';
  const TRANSPARENCY_DEFAULT = 38;
  const TRANSPARENCY_MIN = 0;
  const TRANSPARENCY_MAX = 100;
  // Above this, overlays and chrome fade on to nothing; the tint stops changing.
  const CLEAR_FROM = 70;

  const clamp = (v, lo, hi) => Math.min(hi, Math.max(lo, v));
  const clamp01 = (v) => clamp(v, 0, 1);

  function normalizeColor(value) {
    const raw = String(value ?? '').trim();
    return /^#[0-9a-f]{6}$/i.test(raw) ? raw.toUpperCase() : COLOR_DEFAULT;
  }

  function normalizeTransparency(value) {
    const n = Number(value);
    return Number.isFinite(n) ? clamp(Math.round(n), TRANSPARENCY_MIN, TRANSPARENCY_MAX) : TRANSPARENCY_DEFAULT;
  }

  function hexToRgb(value) {
    const h = normalizeColor(value).slice(1);
    return [parseInt(h.slice(0, 2), 16), parseInt(h.slice(2, 4), 16), parseInt(h.slice(4, 6), 16)];
  }

  function mixRgb(a, b, f) {
    return [
      Math.round(a[0] + (b[0] - a[0]) * f),
      Math.round(a[1] + (b[1] - a[1]) * f),
      Math.round(a[2] + (b[2] - a[2]) * f),
    ];
  }

  function darkenRgb(c, f) { return mixRgb(c, [0, 0, 0], f); }

  function srgbToLinear(v) {
    const s = v / 255;
    return s <= 0.04045 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
  }
  function linearToSrgb(v) {
    const s = v <= 0.0031308 ? 12.92 * v : 1.055 * Math.pow(v, 1 / 2.4) - 0.055;
    return Math.round(clamp01(s) * 255);
  }
  function relativeLuminance(c) {
    return 0.2126 * srgbToLinear(c[0]) + 0.7152 * srgbToLinear(c[1]) + 0.0722 * srgbToLinear(c[2]);
  }
  const CANVAS_LUMINANCE = relativeLuminance([6, 7, 17]);

  /**
   * Dark-theme readability guard: a light tint looks good while the glass is transparent over the dark canvas,
   * but would become a pale solid slab with white text at low transparency. Cap the tint luminance according to how
   * solid the surface is (fully normalized at 0 %, untouched at 70 % when already reasonable). Hue is preserved.
   */
  function darkGlassTint(raw, transparency) {
    const t = Math.min(normalizeTransparency(transparency), CLEAR_FROM);
    const base = 1 - t / 100;
    const target = 0.06 + 0.075 * (t / 70);
    const maxTintLum = Math.max(0.02, (target - (1 - base) * CANVAS_LUMINANCE) / base);
    const rawLum = relativeLuminance(raw);
    if (rawLum <= maxTintLum) return raw.slice();
    const scale = maxTintLum / rawLum;
    return raw.map((v) => linearToSrgb(srgbToLinear(v) * scale));
  }

  function rgba(c, alpha) {
    return `rgba(${c[0]},${c[1]},${c[2]},${Number(clamp01(alpha)).toFixed(3)})`;
  }

  /** Numeric opacity layers. Keep in sync with GlassMaterial.layers() in GlassMaterial.kt. */
  function alphaLayers(transparency, light) {
    const t = normalizeTransparency(transparency);
    const solid = 1 - t / 100;
    // Light surfaces need a little more body against a bright canvas.
    const base = light ? Math.min(1, solid + 0.12) : solid;
    const card = (light ? 0.20 : 0.045) + (light ? 0.70 : 0.80) * Math.pow(base, 2.2);
    // Menus and bars reach 0 at 100 %; cards, fields and buttons below keep a faint body so they can be found.
    const clear = 1 - Math.min(t, CLEAR_FROM) / 100;
    const panel = light ? Math.min(1, clear + 0.12) : clear;
    const fade = t <= CLEAR_FROM ? 1 : (TRANSPARENCY_MAX - t) / (TRANSPARENCY_MAX - CLEAR_FROM);
    // Offsets shrink to zero at 0 % transparency, so every stop is fully opaque there.
    const pane = (offset) => clamp01((panel + offset * (1 - panel)) * fade);
    const lift = (extra) => card + extra * (1 - card);
    return {
      base,
      overlayTop: pane(-0.06),
      overlayMid: pane(0),
      overlayBottom: pane(0.08),
      chromeTop: pane(-0.04),
      chromeBottom: pane(0.01),
      card: clamp01(card),
      cardLow: clamp01(card * 0.55),
      field: clamp01(lift(0.06)),
      control: clamp01(lift(0.10)),
      controlHover: clamp01(lift(0.20)),
      strong: clamp01(lift(0.34)),
    };
  }

  /** CSS custom properties for applyGlass(). `settings` uses the Config field names. */
  function tokens(settings, options) {
    const src = settings || {};
    const transparency = normalizeTransparency(src.transparency ?? src.glassTransparency);
    const color = normalizeColor(src.color ?? src.glassColor);
    const light = !!(options && options.light);
    const a = alphaLayers(transparency, light);
    const white = [255, 255, 255];
    const raw = hexToRgb(color);
    const tint = light ? mixRgb(raw, white, 0.86) : darkGlassTint(raw, transparency);
    const overlayTop = tint;
    const overlayMid = tint;
    const overlayBottom = darkenRgb(tint, light ? 0.06 : 0.45);
    const chromeTop = tint;
    const chromeBottom = darkenRgb(tint, light ? 0.05 : 0.42);
    const cardTint = light ? mixRgb(tint, white, 0.55) : mixRgb(tint, white, 0.14);
    const fieldTint = light ? mixRgb(tint, white, 0.82) : mixRgb(tint, white, 0.04);
    const controlTint = light ? mixRgb(tint, white, 0.65) : mixRgb(tint, white, 0.08);
    const strongTint = light ? mixRgb(tint, white, 0.75) : mixRgb(tint, white, 0.20);
    const overlayTopCss = rgba(overlayTop, a.overlayTop);
    const overlayMidCss = rgba(overlayMid, a.overlayMid);
    const overlayBottomCss = rgba(overlayBottom, a.overlayBottom);
    const chromeTopCss = rgba(chromeTop, a.chromeTop);
    const chromeBottomCss = rgba(chromeBottom, a.chromeBottom);
    const cardCss = rgba(cardTint, a.card);
    const cardLowCss = rgba(cardTint, a.cardLow);
    const fieldCss = rgba(fieldTint, a.field);
    const controlCss = rgba(controlTint, a.control);
    const controlHoverCss = rgba(controlTint, a.controlHover);
    const strongCss = rgba(strongTint, a.strong);
    return {
      transparency,
      color,
      light,
      alphas: a,
      vars: {
        '--lg-overlay-top': overlayTopCss,
        '--lg-overlay-mid': overlayMidCss,
        '--lg-overlay-bottom': overlayBottomCss,
        '--lg-chrome-top': chromeTopCss,
        '--lg-chrome-bottom': chromeBottomCss,
        '--lg-card': cardCss,
        '--lg-card-low': cardLowCss,
        '--lg-field': fieldCss,
        '--lg-control': controlCss,
        '--lg-control-hover': controlHoverCss,
        '--lg-strong': strongCss,
        // Legacy aliases read by older components and third-party snippets.
        '--glass-menu-top': overlayTopCss,
        '--glass-menu-mid': overlayMidCss,
        '--glass-menu-bottom': overlayBottomCss,
        '--glass-bar-top': chromeTopCss,
        '--glass-bar-bottom': chromeBottomCss,
        '--glass-card': cardCss,
        '--glass-card-low': cardLowCss,
        '--glass': controlCss,
        '--glass-2': controlHoverCss,
        '--glass-3': strongCss,
        '--glass-hover': controlHoverCss,
      },
    };
  }

  return {
    COLOR_DEFAULT,
    TRANSPARENCY_DEFAULT,
    TRANSPARENCY_MIN,
    TRANSPARENCY_MAX,
    clamp,
    normalizeColor,
    normalizeTransparency,
    hexToRgb,
    mixRgb,
    darkenRgb,
    relativeLuminance,
    darkGlassTint,
    rgba,
    alphaLayers,
    tokens,
  };
});
