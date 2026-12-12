# UI mock and remote-control checks

Serves `app/src/main/assets/web` with a fake backend so the web UI can be checked without a device.

    node tools/ui-mock/server.js app/src/main/assets/web 8099 &
    node tools/ui-mock/keys.js /tmp/keys        # D-pad checks (column focus, overlay menu, endless Discover)
    node tools/ui-mock/shot.js /tmp/shots tv,wide,phone /home /title/movie/tt1000001

Needs Node and Playwright with Chromium. Results are screenshots plus PASS/FAIL lines; it does not replace a check on the TV.
