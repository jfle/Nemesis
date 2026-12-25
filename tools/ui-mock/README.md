# UI mock, glass tests and remote-control checks

Everything here works without a TV: `server.js` serves `app/src/main/assets/web` with a realistic fake backend.

## Automated checks (run from the player repo root)

```sh
node --test tools/ui-mock/glass.test.js     # pure liquid-glass token contract (0/38/70/100 %, dark/light)
node tools/ui-mock/ui-check.js              # starts its own mock server; 300+ browser checks

# D-pad column / rail / endless-Discover checks against an already running mock server:
node tools/ui-mock/server.js app/src/main/assets/web 8099 &
node tools/ui-mock/keys.js ./shots-keys
```

`ui-check.js` needs Node 24+ and Playwright (or `playwright-core`) with Chromium. If Chrome/Chromium is not found
automatically, set `CHROME_PATH`. Optional screenshots: `UI_SHOTS=./shots-ui node tools/ui-mock/ui-check.js`.
It checks computed glass surfaces vs `glass.js` tokens on TV 960×540, wide 1440×900 and phone 412×915 in dark and
light at 0/38/70/100 % transparency, real Settings slider/swatch persistence, the TV rail and phone drawer D-pad flows,
wrapped Settings tabs, title-page columns, Greek labels, uiZoom 130 %, the browser-remote variant and representative
routes for errors/overflow.

`shot.js` is the older ad-hoc screenshot helper (`node tools/ui-mock/shot.js ./shots tv,wide,phone /home ...`).
These checks do not replace a final look on the TV, but catch layout, token and focus regressions before building an APK.
