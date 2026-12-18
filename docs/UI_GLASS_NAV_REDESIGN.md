# UI review and redesign — liquid glass & navigation (6.20)

## 1. Audit findings (current 6.19.1 + accessibility fixes)

### Liquid glass
1. **Transparency is not one system.** `app.css` contains four generations of surface styles (6.0, 6.6/6.7, 6.15, 6.16 + the 6.20 patch from the accessibility branch). They use different variables (`--glass`, `--glass-card`, `--glass-menu-*`, `--glass-bar-*`), hard-coded `rgba(...)` values and differing `backdrop-filter` rules.
2. **Content cards barely react to the setting.**
   - Dark: `applyGlass()` moves cards from only 0.072 alpha (0 %) to 0.025 (70 %) because `cardA = (1 - t/100) * 0.072`.
   - Light: cards are pinned at 0.16 alpha for every slider value because of `Math.min(.16, ... .72)`.
   - Neither endpoint is solid: 0 % transparency still leaves cards translucent and the top header stop at 0.91 alpha.
3. **Native and web disagree.** `glassPanelDrawable()` adds +.14/+.08/+.02 alpha for dialogs (`soft = true`), so at 38 % a native subtitle dialog is ≈ .76/.70/.64 while a web sheet is ≈ .60/.62/.65. At 70 % native is ≈ .54/.48/.42 vs web ≈ .26/.30/.36.
4. **Same component, different surface across breakpoints.** Wide screens blur settings cards (`backdrop-filter: var(--glass-blur)`) while TV removes it, but both keep the same low card alpha; TV therefore loses both body and blur. Buttons/chips use a different token set from cards; settings tabs use the chrome gradient; `.mright`, `.settings-tabs`, `.app-tile`, `.mright .ep` and `.back` each implement their own recipes.
5. **Hard-coded layers bypass the user setting.** `bg_glass_dialog.xml` (#B8252848…), `.poster .rate` (fixed rgba), `.sheet-chrome` (blends menu top manually), `.cert-card .fingerprint`, `.storage-available`, `.home-feature` etc.
6. **Generic native dialogs are static.** Only `showSubtitleMenu()` applies the dynamic glass drawable; other `AlertDialog.Builder` dialogs inherit `Theme.Atlas.GlassDialog` / `bg_glass_dialog.xml` and never follow the transparency or colour setting.
7. **System surfaces drift.** Web canvas is `#060711`, `MainActivity.surfaceColor` is `#11101c` and `themes.xml` uses `#0B0D19`. Light theme never updates the Android status/navigation bars.

### Navigation
1. **TV drawer clips its destinations.** At 960×540 CSS px the expanded overlay drawer fits the brand header, then `#tabs` (flex item without `min-height: 0`) is overlapped by `.nav-guide`; Search is half visible and Settings is unreachable without discovering that the drawer scrolls.
2. **Persistent navigation is hidden behind a menu pill.** On TV/widescreen, every top-level switch needs Left/OK/open/select/Right. The Menu pill overlaps the header and reserves 132 px of left padding on every page (`.top`, `.mtop`), while still hiding on scroll.
3. **Settings tabs overflow invisibly.** 10 horizontal tabs in a `flex-wrap: nowrap; overflow-x: auto` pill cut off at “Integrati…” at 960 px; users see no affordance that four more tabs exist.
4. **Narrow header crowding.** On phones the floating Menu pill (with text) overlaps the header pill; the header reserves 114 px and the title is cramped next to two actions.
5. **Focus model has no rail mode.** `navigation.js` only knows the overlay drawer: `open()` is also invoked by ArrowLeft at the content edge, so a persistent rail needs explicit enter/exit semantics and must never trap focus.
6. **D-pad order across wrapping controls** needs verification once the settings tabs wrap into multiple rows.

## 2. Redesign plan

### A. One glass material (web + native)
- Add `assets/web/glass.js` (`AtlasGlass`) as the pure single source of truth; `GlassMaterial.kt` mirrors the same formulas and is unit-tested with the same endpoint values.
- Inputs: `transparency` 0–70, `color` #RRGGBB, theme (`dark`/`light`). `solid = 1 - transparency / 100`; light surfaces use `base = min(1, solid + .12)`.
- Families:
  - **Overlay** (drawer, sheet, toast, native menus/dialogs): `top = base - .06(1-base)`, `mid = base`, `bottom = base + .08(1-base)`; bottom tint darkened (.45 dark, .06 light).
  - **Chrome** (header, rail, settings tabs, menu pill, pills/round buttons): `top = base - .04(1-base)`, `bottom = base + .01(1-base)`; bottom tint darkened (.42 dark, .05 light).
  - **Content** (cards, fields, controls, tiles): `card = base + gain` curve `base^2.2` (dark `.045 + .80·base^2.2`, light `.20 + .70·base^2.2`); field/control/hover/strong add +.06/+.10/+.20/+.32 alpha, clamped. Near-opaque at 0 %, readable floor at 70 %.
- Blur policy: only **overlay** and **chrome** use live `backdrop-filter` (heavier for overlays; TV uses the lighter `--glass-blur-tv`). Content cards never use blur, on any device, so TV and desktop match.
- Media scrims that sit on artwork (poster rating chips, watch-progress tracks, hero/title gradients, subtitle preview, screensaver) stay fixed dark scrims by design.
- CSS: add one final canonical layer (6.20) with a strict selector inventory; remove the ad-hoc accessibility colour patch that it supersedes. Legacy variables remain aliases of the canonical tokens.
- Native: `GlassPanelDrawable` uses the same overlay/chrome formulas; introduce `GlassAlertDialog.Builder` that applies dynamic glass to every AlertDialog after creation; update static `bg_glass_dialog.xml` to the default material; align `MainActivity`/theme system colours with the canvas and sync light/dark system bars from `applyTheme()`.

### B. Adaptive navigation
- **TV & wide (≥ 1000 px CSS or Android TV):** persistent floating glass rail on the left (84 px, 12 px inset, rounded 26 px, logo + Home, Library, Discover, Search, Downloads, Local, My Apps, Settings pinned at the bottom). No overlay drawer, no Menu pill, no 132 px header offset. Left at the content edge focuses the active rail item; Up/Down moves in the rail; Right returns to the last content control (or first page control). Active item and focus are always visible.
- **Phone & tablet (< 1000 px, non-TV):** drawer overlay retained, with flex column fix (`#tabs` scrolls in `min-height: 0` region, guide pinned/hidden on short screens) and an integrated icon-only Menu button inside the header (44–46 px) so the header stays compact.
- **Settings:** category tabs wrap into a visible pill cloud (two rows at 960 px) with no horizontal clipping; keyboard/D-pad geometry handles row changes.
- Header, title page `.mtop`, and page gutters adapt to rail vs drawer through `body.nav-rail` class computed by `navigation.js`.
- Keep existing routes/hashes, focus bookmarks, focus sounds, Home/Back hooks, and accessible names.

### C. Visual consistency pass
- Overlay, chrome and content recipes applied uniformly: header, rail, drawer, sheet/backdrop/chrome, toast, settings tabs, buttons, chips, fields, switches, cards, list rows, hero meta, title pills, `.mright`, app tiles, search field, pairing/account cards, auth/welcome cards, radios/swatches.
- Focus-visible rings (3 px `--focus` + accent glow) and hover/pressed states kept consistent with tokens; text contrast checked in dark/light and at 0/38/70 % transparency.
- Light theme: proper white/glass cards with dark text; no more ghost cards; system bars follow theme.

## 3. Test plan

### Automated
1. **Node unit tests** (`tools/ui-mock/glass.test.js`): clamping, defaults, endpoints (0 % solid overlays/chrome, near-opaque content; 70 % transparent overlays, floor on content), monotonic scaling, light-theme card response, colour mixing, token aliases.
2. **Kotlin JUnit** (`GlassMaterialTest`): same endpoint numbers/alphas, colour parsing/clamping, monotonicity, ARGB packing.
3. **Browser audit / regression** (`tools/ui-mock/ui-check.js`, headless Chrome via Playwright against `tools/ui-mock/server.js`):
   - compute tokens and compare computed CSS backgrounds on header, rail/drawer, sheet, toast, settings tabs, cards, buttons, fields at 0/38/70 in dark + light (TV 960×540, wide 1440×900, phone 412×915);
   - check nothing clips horizontally (`scrollWidth <= clientWidth` on settings tabs, drawer links, header) and drawer items including Settings are reachable at 960×540 and 412×915;
   - D-pad: Left from content enters rail, Up/Down cycles, Right returns, Enter navigates; drawer open/close/escape/focus return; settings tabs all present and reachable by arrows;
   - existing `keys.js` column/menu/discover checks updated for rail; console/page errors are zero;
   - screenshots at TV/wide/phone × dark/light × glass 0/38/70 for manual review.
4. **Gradle:** `testDebugUnitTest`, `compileDebugKotlin`, `assembleRelease` (signed with existing release key for a side-loadable dev APK).
5. **On-device check:** try adb to living TV; if unreachable document that visual verification is via headless Chrome TV/wide/phone profiles and the accessibility state on the TV needs re-check when adb returns.

### Manual/visual review checklist
- Home, Library, Discover, Search, Downloads, Local, My Apps, Settings (all 10 tabs), title movie/series, action sheet, title sheet, calendar/sources/about/config-master, remote-browser variant (APP=false).
- Dark/light, glass 0/38/70, custom tint, Greek labels, uiZoom 100/130, reduced motion, focus rings, no clipped text.

## 4. Implementation order
1. `glass.js` + tests + web wiring.
2. Kotlin `GlassMaterial.kt` + `GlassAlertDialog.kt` + drawable/theme/MainActivity parity + tests.
3. `navigation.js` modes + `index.html` maintenance + CSS 6.20 layer.
4. Mock backend completion + automated browser checks + screenshots; iterate on visual findings.
5. Full Gradle verification and signed dev APK; update changelog/memory.

## 5. Verification record (6.20.0)

- **Unit / build checks**
  - `node --test tools/ui-mock/glass.test.js`: 9 passed (includes dark-theme light-tint normalization for solid glass).
  - `GlassMaterialTest` (JUnit): 9 passed, 0 failures (verified in `testDebugUnitTest` XML).
  - `./gradlew testDebugUnitTest compileDebugKotlin --quiet --console=plain`: exit 0.
  - `./gradlew assembleRelease --quiet --console=plain` with the existing release keystore: signed **AtlasMedia Player 6.20.0 / versionCode 140** APK, certificate `CN=Nemesis Player` (SHA-256 `52befc475df8c08bc19c3166502a15de4695b4ac8ec808a5351afd3075906b8c`); release artifact `outputs\AtlasMediaPlayer-6.20.0.apk` (174,290,914 bytes, sha256 `09389272c8fee0750c68b52b6456af1cbdf81b687407b45b7603e75d9b99ad99`), byte-identical to the `AtlasMediaPlayer-6.20.0-ui-dev.apk` build installed on the TV.
  - `node --check` on `glass.js`, `navigation.js`, `app.js`, `i18n.js`, `saver.js`, `tools/ui-mock/server.js`: clean.
  - `AlertDialog.Builder.show()` bytecode verified to call the virtual `create()`, so `GlassAlertDialog.Builder` styles every dialog created through `.show()` as well as explicit `.create()`.
- **Follow-up commit `99a24d1` (code 139 -> 140)**
  - `navigation.js` `keepsArrow`: only Left/Right stay on `input[type=range]`; Up/Down leave the Liquid glass transparency slider for the adjacent row, so the remote is no longer trapped there (Left/Right still adjust the percentage).
  - `AiTranslator.kt`: final automatic retry delay extended to 15 s (`1, 3, 8, 15 s`), paired with Server 1.18.3 batch splitting for embedded subtitle translation. Changelog updated (`6.20.0`), versionCode bumped to 140, APK rebuilt (same visual assets/UI code as code 139 plus these fixes).
- **Browser regression (`tools/ui-mock/ui-check.js`)**: **315 passed, 0 failed**, covering:
  - computed glass surfaces vs `AtlasGlass` tokens at 0/38/70 % in dark + light on TV 960×540, wide 1440×900 and phone 412×915;
  - TV/wide parity, TV lighter blur vs wide heavy blur, no live blur on content cards;
  - real Settings slider and colour swatch save/persist/apply;
  - rail D-pad flows (Left/Right focus return, Up/Down, Enter navigation, Settings pinned and reachable, active state);
  - **transparency slider D-pad checks**: Right/Left change the value and keep slider focus; Down leaves the slider for the row below; Up returns to it (added in `99a24d1`, 6 checks across TV/wide);
  - phone/short-window drawer flows (keyboard entry, Settings reachable and scrolled into view, Right/Escape close and focus return, short-screen guide hidden);
  - settings tab cloud wrapping at 960×540 and phone, all 10 tabs unclipped; keyboard to wrapped row on TV and content below on single-row wide;
  - title-page column navigation + pinned column fix, Greek rail/drawer labels and aria labels, uiZoom 130 %, remote-browser (no Android bridge) variant, representative routes for errors/overflow/sheets.
- **Legacy remote-control checks (`tools/ui-mock/keys.js`, updated for rail)**: all passed (episodes column 12× Down/Up, details column, rail focus return, rail stays visible while scrolled, Discover endless loading).
- **Visual findings fixed during review**
  - Light theme: hero text, poster captions, title page text and episode panel were unreadable/low contrast; added dark scrims + light ink on artwork and a readability scrim under `.mright`.
  - Glass colour / theme rows squeezed descriptions in the 960 px two-column settings grid; controls now stack below the label.
  - Light cards now visibly respond across 0/38/70 % (previously pinned at .16 alpha).
  - Fixed side-by-side title panels being treated as ordinary rows (inverted `besides` check in `columnOf`).
  - Removed the stale `/sw.js` service-worker registration that logged a 404 in the browser-remote variant.
  - TV rail fits all 8 destinations including Settings at 960×540; rail scrolls to the focused destination at uiZoom 130 %.
  - Physical-TV check with custom tint `#AD99A8` at 0 % showed white/muted text on a pale solid surface; added a luminance guard in `glass.js` and `GlassMaterial.kt` (light custom tints are darkened toward a deeper shade of the same hue as transparency approaches 0 %, unchanged for default dark tints and at 70 %). Covered by unit + JUnit tests and re-checked on the device.
  - Only 0.1 px rounding differences between `glass.js` tokens and computed styles; TV/wide use identical tokens, only blur radius differs (TV 18 px, wide 22/30 px).
- **Physical living TV (`192.168.1.80:5555`, MiTV-AFMU0, 1920×1080, Greek, uiZoom 70, custom glass `#AD99A8`):**
  - Release build `outputs\AtlasMediaPlayer-6.20.0.apk` (6.20.0 / code 140, 174,290,914 bytes, sha256 `09389272c8fee0750c68b52b6456af1cbdf81b687407b45b7603e75d9b99ad99`) first installed as `AtlasMediaPlayer-6.20.0-ui-dev.apk` over 6.19.1 at 12:28 on 2026-12-18. After install: `RemoteWatcher` accessibility still enabled, `ACCESS_RESTRICTED_SETTINGS=allow`, `WRITE_SECURE_SETTINGS` granted, `/api/remote/status` service `on`/`bound` with `canRestore=true`, `missing=[]`, mappings intact, HOME role still held.
  - Home screen rendered the persistent rail with Greek labels (Αρχική, Βιβλιοθήκη, Ανακάλυψη, Αναζήτηση, Λήψεις, Τοπικά, Εφαρμογές, Ρυθμίσεις pinned at the bottom).
  - D-pad verified on device: Down focused Ημερολόγιο, Down moved to Προβολή σειράς (hero CTA), Left entered the rail on Αρχική with a visible focus ring, Down×2 + OK opened Ανακάλυψη (Categories focused on arrival), and `nemesis://open/settings` opened Ρυθμίσεις with all ten Greek tabs visible and the Έκδοση 6.20.0 header.
  - Glass slider endpoints verified through real Config (with the final tint-guard build): transparency 0 showed solid dark rose-grey header/rail/cards with readable white and muted text; restoring 70 returned the lighter translucent look; original `glassTransparency=70, glassColor=#AD99A8, uiLanguage=el, uiZoom=70` restored afterwards. After the 12:28 code-140 install, `/api/config` was observed at `glassTransparency=0`, `glassColor=#AD99A8`, `uiLanguage=el`, `uiZoom=70`, `remoteKeysEnabled=true`; remote service stayed on/bound and opening Settings produced no logcat crashes. (At the final release/merge pass later on 2026-12-18 the TV's ADB endpoint was not responding; the code-140 build had already been installed and checked before that.)
  - No `AndroidRuntime` crashes or WebView console interface errors in logcat during the device pass.
- **Release completion:** branch merged fast-forward into `main`, pushed to `origin/main`, tagged `v6.20.0`, GitHub release `AtlasMedia Player 6.20.0` published with `AtlasMediaPlayer-6.20.0.apk` (see workspace memory / release page).
