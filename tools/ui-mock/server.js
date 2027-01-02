// Local mock backend for the AtlasMedia Player web UI. Serves app/src/main/assets/web with realistic fake data.
// Usage: node tools/ui-mock/server.js app/src/main/assets/web 8099
const http = require('http'), fs = require('fs'), path = require('path');
const WEB = path.resolve(process.argv[2] || 'app/src/main/assets/web');
const PORT = +process.argv[3] || 8099;
const hues = [12, 205, 280, 150, 35, 330, 190, 260, 95, 0];
const names = ['Northern Lights', 'The Long Night', 'Paper Tigers', 'Silent Harbor', 'Glass Kingdom', 'Ember Road', 'Night Shift', 'Blue Hour', 'The Orchard', 'Static'];
const poster = (i, w = 300, h = 450) => `/mock/img/${i}/${w}/${h}.svg`;
const item = (i, type = i % 2 ? 'series' : 'movie') => ({
  id: 'tt' + (1000000 + i), type, name: names[i % 10], title: names[i % 10], year: 2015 + (i % 10),
  poster: poster(i), background: poster(i, 1280, 720), description: 'A quiet story about light, distance and the people who wait for each other through long winters.',
  rating: (6 + (i % 4) * 0.7).toFixed(1),
});
const libraryItem = (i) => ({
  ...item(i), size: 2.1e9, runtime: '1h 58m', subs: [{ code: 'eng', badge: 'Synced', sync: 'ok' }],
  episodes: i % 2 ? [{ season: 1, episode: 1, title: 'Pilot', subs: [], size: 1.2e9, watched: true }] : [],
});
const cfg = {
  streamProviders: process.env.MOCK_NO_SOURCE ? [] : ['https://example/manifest.json'], signedIn: true, accountEmail: 'Living room',
  quality: 'auto', player: 'media3', translationLanguage: 'ell', subtitleSources: ['eng', 'fra'],
  showSourceFallback: true, translationLanguages: { ell: 'Greek', eng: 'English', fra: 'French', deu: 'German' },
  subSize: 1, subColor: '#ffffff', subBackground: 'semi', subOutline: 'shadow', audioLanguage: 'eng',
  audioOptions: { eng: 'English', ell: 'Greek' }, audioOrder: ['eng'], uiLanguage: 'en', uiZoom: 100,
  catalogRegion: 'GR', catalogLanguage: 'en-US', hasSources: true, autoOnlineSubs: true, seekSeconds: 10, introSkip: 'auto',
  streamRules: {}, contentRules: {}, myApps: [], downloadDir: '/storage/emulated/0/Nemesis',
  deviceCaps: 'Android TV · 4K HDR', localModel: null, glassTransparency: 38, glassColor: '#232646',
  navSounds: true, showTitles: false, blurUnwatched: false, homeReturnHome: true, homeBackStays: true,
  myAppsShowRecent: true, myAppsShowAll: true, remoteKeysEnabled: true, remoteKeys: { netflix: 'gr.fletouris.nemesis', prime: 'default', youtube: 'com.google.android.youtube.tv', apps: 'gr.fletouris.nemesis', back: 'default', home: 'gr.fletouris.nemesis' },
  smartDownloads: true, deleteWatched: false, preferCompatible: false, safeAutoStreams: true, passthrough: false,
  progressiveSeek: true, autoplayNext: true, prepareBeforePlay: true, nextPopup: 15, playerFallback: true,
  matchFrameRate: true, tunneling: true, progressSync: true, episodeAlerts: false, autoUpdate: true,
  screenSaver: false, saverDelay: 5, saverContent: 'smart', saverDim: 15, saverSleep: 15, wifiOnly: false,
  nightOnly: false, nightStart: 1, nightEnd: 7, storageLimitGb: 0, maxConcurrent: 1, allFiles: false,
  launchOnBoot: false, homeAssistantUrl: 'http://192.168.1.128:8123', hasHomeAssistantToken: false, homeAssistantDevice: 'Living Room TV',
};
const remoteStatus = {
  enabled: true, service: 'on', masterOn: true, listed: true, componentEnabled: true, bound: true,
  restrictedAllowed: true, active: true, missing: [], canRestore: true, repair: { running: false, ok: true, message: '' },
  buttons: ['netflix', 'prime', 'youtube', 'apps', 'back', 'home'].map((id) => ({ id, value: cfg.remoteKeys[id] || 'default' })),
  apps: [
    { pkg: 'gr.fletouris.nemesis', label: 'AtlasMedia Player', installed: true },
    { pkg: 'com.netflix.ninja', label: 'Netflix', installed: true },
    { pkg: 'com.google.android.youtube.tv', label: 'YouTube', installed: true },
    { pkg: 'com.google.android.tvlauncher', label: 'Google TV', installed: true },
  ],
};
const qrSvg = 'data:image/svg+xml,' + encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 21 21"><rect width="21" height="21" fill="#fff"/><g fill="#12131a"><rect x="1" y="1" width="6" height="6"/><rect x="2" y="2" width="4" height="4" fill="#fff"/><rect x="3" y="3" width="2" height="2"/><rect x="14" y="1" width="6" height="6"/><rect x="15" y="2" width="4" height="4" fill="#fff"/><rect x="16" y="3" width="2" height="2"/><rect x="1" y="14" width="6" height="6"/><rect x="2" y="15" width="4" height="4" fill="#fff"/><rect x="3" y="16" width="2" height="2"/><rect x="9" y="2" width="2" height="2"/><rect x="10" y="5" width="3" height="2"/><rect x="8" y="8" width="3" height="3"/><rect x="13" y="9" width="2" height="3"/><rect x="16" y="11" width="3" height="2"/><rect x="9" y="13" width="3" height="2"/><rect x="13" y="14" width="2" height="4"/><rect x="17" y="15" width="2" height="3"/></g></svg>');
const exploreCard = (i) => ({ mediaType: i % 2 ? 'series' : 'movie', tmdbId: String(700 + i), imdbId: 'tt' + (1000000 + i), title: names[i % 10], year: 2024, poster: poster(i), background: poster(i, 1920, 1080), overview: 'A short description.', voteAverage: 7.4, providers: ['Netflix'], feedback: null, why: { because: [names[(i + 1) % 10]], people: [], genres: ['crime'] } });
const routes = {
  '/api/screensaver': () => ({ slides: [0, 3, 4].map((i, n) => ({ ...item(i), label: ['Next: S02E04', 'S03E01', ''][n], kind: ['continue', 'upcoming', 'library'][n], release: Date.now() + 86400000, logo: null })) }),
  '/api/config': () => cfg,
  '/api/library': () => ({ library: [libraryItem(1), libraryItem(2)], jobs: [], progress: {}, notices: [], disk: { free: 4e10, total: 1.2e11 }, downloadDir: cfg.downloadDir, settings: cfg }),
  '/api/continue': () => ({ items: [0, 3, 5, 7].map(i => ({ ...item(i), poster: poster(i, 640, 360), label: i % 2 ? 'S2 · E4' : '42 min left', epTitle: i % 2 ? 'The Crossing' : '', pct: 20 + i * 9, next: 'tt' + (1000000 + i) + ':2:4' })) }),
  '/api/discover': () => ({ rows: [['Popular movies', 0], ['Popular series', 1], ['New on streaming', 2]].map(([title, k]) => ({ title, items: Array.from({ length: 12 }, (_, j) => item(j + k * 3)) })) }),
  '/api/account-library': () => ({ signedIn: true, items: Array.from({ length: 10 }, (_, j) => ({ ...item(j), status: ['watched', 'progress', 'new'][j % 3], pct: 40, lastWatched: Date.now() - j * 1e7 })) }),
  '/api/server/status': () => ({ configured: true, signedIn: true, server: 'AtlasMedia (Home Assistant)', profile: 'My Profile', pendingChanges: 0, lastError: null, skippedTitles: 2, addresses: [{ id: 'a1', label: 'Home network · 192.168.1.20', kind: 'lan', current: false, state: 'unreachable' }, { id: 'a3', label: 'Remote · myhome.dyndns.org:8443', kind: 'remote', pinned: true, current: true, state: 'ok' }, { id: 'a2', label: 'Home Assistant Cloud', kind: 'cloud', current: false, state: 'untested' }], pairing: null }),
  '/api/server/pair/start': () => ({ userCode: 'WXYZ-4821', verificationUri: 'http://192.168.1.20:8787/device', expiresAt: Date.now() + 600000, interval: 5, qr: null, link: '' }),
  '/api/server/pair/status': () => ({ state: 'pending', expiresAt: Date.now() + 500000 }),
  '/api/server/title': () => ({ rating: 8, favorite: true, watchlist: false }),
  '/api/server/watchlist': () => ({ items: [4, 6, 8, 9, 2].map(i => ({ mediaType: i % 2 ? 'series' : 'movie', tmdbId: String(500 + i), imdbId: 'tt' + (1000000 + i), title: names[i % 10], poster: poster(i, 300, 450) })) }),
  '/api/server/notifications': (u) => ({ unreadCount: 2, notifications: [
    { id: 'n1', title: names[3], message: 'S02E05 · The Long Night is out', season: 2, episode: 5, imdbId: 'tt1000003', createdAt: new Date().toISOString(), readAt: null },
    { id: 'n2', title: names[5], message: 'S01E08 · Cold Harbour is out', season: 1, episode: 8, imdbId: 'tt1000005', createdAt: new Date(Date.now() - 864e5).toISOString(), readAt: null },
    { id: 'n3', title: names[7], message: 'S04E01 · Return is out', season: 4, episode: 1, imdbId: 'tt1000007', createdAt: new Date(Date.now() - 4 * 864e5).toISOString(), readAt: '2026-12-01' }].filter(n => u.searchParams.get('unread') !== 'true' || !n.readAt) }),
  '/api/title/movie/tt1000001': () => ({ ...item(1), type: 'movie', name: names[1], background: poster(1, 1920, 1080), description: 'A cartographer maps a city that rearranges itself every night, and finds her own street missing.', genres: ['Drama', 'Mystery'], year: 2025, runtime: '1h 58m', rating: '7.8', online: true, download: { state: 'none' }, watch: null, saved: true, trailer: null, cast: [] }),
  '/api/title/series/tt1000003': () => ({ ...item(3), type: 'series', name: names[3], background: poster(3, 1920, 1080), genres: ['Drama'], online: true, upNext: 'tt1000003:1:1', watch: null, saved: true, cast: [],
    seasons: [1, 2].map(sn => ({ season: sn, episodes: Array.from({ length: 10 }, (_, k) => ({ id: `tt1000003:${sn}:${k + 1}`, season: sn, episode: k + 1, title: `Episode ${k + 1}`, overview: 'Something happens in the harbor.', released: '2025-01-0' + ((k % 9) + 1), thumbnail: poster(k, 320, 180), download: { state: 'none' }, watched: k < 2 })) })) }),
  '/api/explore/options': () => ({ genres: [{ id: 'crime' }, { id: 'drama' }], providers: [{ id: 'netflix', label: 'Netflix' }], themes: [{ id: 'speed', label: 'Speed', el: 'Speed' }, { id: 'cars', label: 'Cars', el: 'Αυτοκίνητα', parent: 'speed' }], shelves: [], ai: false }),
  '/api/explore/home': () => ({ history: 'full', taste: { name: 'Alex', styles: [{ kind: 'genre', id: 'crime', titles: 12, people: [{ id: 1, name: 'Sam Example', photo: null, titles: ['One', 'Two'] }, { id: 2, name: 'Kim Example', photo: null, titles: ['One'] }] }, { kind: 'genre', id: 'drama', titles: 9, people: [] }] }, hero: exploreCard(0), rows: [{ kind: 'series', subject: '', items: Array.from({ length: 10 }, (_, j) => exploreCard(j + 1)) }] }),
  '/api/explore/search': () => ({ results: Array.from({ length: 12 }, (_, j) => exploreCard(j)), nextPage: null }),
  '/api/explore/suggest': () => ({ chips: [{ kind: 'genre', id: 'crime' }], people: [], titles: [] }),
  '/api/discover/filters': () => ({ catalogs: [{ type: 'movie', id: 'top', name: 'Popular', options: [], genres: [], years: false }] }),
  '/api/discover/page': (u) => { const skip = +u.searchParams.get('skip') || 0; return { items: Array.from({ length: 20 }, (_, j) => ({ ...item(skip + j), id: 'tt' + (2000000 + skip + j), name: names[(skip + j) % 10], type: 'movie' })), nextSkip: skip < 80 ? skip + 20 : 0 }; },
  '/api/server/add': () => ({ configured: true, signedIn: true, addresses: [], certificate: { address: 'Remote · 203.0.113.7:8443', fingerprint: '3F:A1:9C:00:7E:42:B8:D1:65:0A:9F:2C:11:E3:7B:54:C9:08:AE:61:F0:3D:92:47:BB:16:5E:C2:88:0D:74:39', subject: 'CN=nemesis', expires: Date.parse('2027-12-01') } }),
  '/api/categories': () => ({ categories: [{ id: 'c_reality', name: 'Reality', description: 'Storage, auctions, restoration, makeovers and competitions.', titles: ['tt1000001', 'tt1000003'], keywords: ['reality'] }, { id: 'c_speed', name: 'Speed', description: 'Cars, bikes, racing, builds and repairs.', titles: ['tt1000005'], keywords: [] }] }),
  '/api/categories/titles': () => ({ items: [{ id: 'tt1000001', name: names[1], type: 'movie', year: '2025' }, { id: 'tt1000003', name: names[3], type: 'series', year: '2021–' }] }),
  '/api/ai/config': () => ({ mode: 'fallback', localEnabled: false, localUrl: 'http://192.168.1.35:1234/v1', localModel: 'llama-krikri-8b-instruct@q4_k_m',
    providers: [{ id: 'p1', kind: 'deepseek', label: 'DeepSeek', model: '', enabled: true, hasKey: true, keyTail: 'a1b2', defaultModel: 'deepseek-chat' }],
    kinds: [{ id: 'deepseek', label: 'DeepSeek', model: 'deepseek-chat', baseUrl: 'https://api.deepseek.com/v1', keyUrl: 'https://platform.deepseek.com' }, { id: 'custom', label: 'Own server (OpenAI-compatible)', model: '', baseUrl: 'http://192.168.1.10:1234/v1', keyUrl: '' }] }),
  '/api/update': () => ({ current: '6.20.0', latest: '6.20.0' }),
  '/api/apps': () => ({ apps: [{ pkg: 'com.netflix.ninja', label: 'Netflix', installed: true, hidden: false }, { pkg: 'com.google.android.youtube.tv', label: 'YouTube', installed: true, hidden: false }], hidden: [], unlocked: false, hasPin: false }),
  '/api/apps/installed': () => ({ apps: [{ pkg: 'com.netflix.ninja', label: 'Netflix', added: true }, { pkg: 'com.google.android.youtube.tv', label: 'YouTube', added: true }, { pkg: 'com.google.android.tvlauncher', label: 'Google TV', added: false }] }),
  '/api/local': () => ({ libraries: [], items: [], scanning: false }),
  '/api/local/volumes': () => ({ volumes: [], allFiles: false }),
  '/api/remote': () => ({ enabled: true, remote: false, deviceName: 'Living Room TV', url: 'http://192.168.1.80:7710', code: '482913', qr: qrSvg, expiresIn: 540, sessions: [{ id: 's1', name: 'Pixel 8 · Chrome', lastSeen: Date.now() - 300000 }] }),
  '/api/home/status': () => ({ home: true, package: 'gr.fletouris.nemesis', label: 'AtlasMedia Player', canRequest: true }),
  '/api/wifi/lock': () => ({ supported: true, enabled: false, configured: true, ssid: 'Fletouris5G', bssid: 'F4:2D:06:7F:E1:28', hasPassword: true, approval: 'approved', suggestionPresent: true, state: 'off', error: null }),
  '/api/remote/status': () => remoteStatus,
  '/api/calendar': () => ({ items: [0, 3, 5].map(i => ({ imdbId: 'tt' + (1000000 + i), type: i % 2 ? 'series' : 'movie', title: names[i % 10], poster: poster(i), season: 2, episode: 4, episodeTitle: 'The Crossing', airDate: new Date(Date.now() + (i + 1) * 864e5).toISOString().slice(0, 10) })) }),
  '/api/rules/options': () => ({
    streamDefaults: { cachedOnly: false, excludeCam: true, excludeTv: true, excludeDvd: false, excludeRemux: false, exclude3d: true, excludeDv: false, excludeHdr: false, excludeHevc: false, excludeAv1: false, minRes: 'any', maxRes: 'any', movieMinGb: 0, movieMaxGb: 0, episodeMinGb: 0, episodeMaxGb: 0, audioLanguages: [], audioStrict: false, preferSurround: true, preferredGroups: [], blockedGroups: ['YIFY'], excludedKeywords: ['HC'], requiredKeywords: [], emphasis: 'balanced', maxResults: 20, perResolution: 3, whenNoneMatch: 'relax' },
    contentDefaults: { hideAnime: false, countries: [], languages: [] },
    countries: [{ code: 'GR', name: 'Greece' }, { code: 'US', name: 'United States' }],
    languages: [{ code: 'eng', name: 'English' }, { code: 'ell', name: 'Greek' }, { code: 'fra', name: 'French' }],
    audioOptions: { eng: 'English', ell: 'Greek', fra: 'French' },
  }),
  '/api/search': (u) => ({ results: Array.from({ length: 6 }, (_, j) => item(j)) }),
  '/api/sources/aiostreams': () => ({ example: 'https://aiostreams.elfhosted.com/', url: 'https://aiostreams.elfhosted.com/', qr: process.env.MOCK_QR || null }),
  '/api/config-replication': () => ({ configured: false, enabled: false }),
};
function streamList() {
  return { streams: [0, 1, 2].map((i) => ({ ...item(i), resolution: ['4K', '1080p', '720p'][i], size: [8e9, 3e9, 1e9][i], cached: true, score: 90 - i * 10, filename: `${names[i]}.2025.2160p.WEB-DL.mkv`, audio: 'English', subtitles: ['English'] })), library: [], disk: null };
}
// Poster-like artwork for fictional titles: sky gradient, a glowing sun or moon, layered hills or a skyline,
// grain, and the title set in large type on portrait posters.
function art(i, w, h, hue) {
  const h2 = (hue + 40) % 360, portrait = h > w, s = Math.min(w, h);
  const rnd = (k) => { const x = Math.sin(i * 97 + k * 13.7) * 10000; return x - Math.floor(x); };
  const sunX = w * (0.25 + rnd(1) * 0.5), sunY = h * (portrait ? 0.34 : 0.38), sunR = s * (0.14 + rnd(2) * 0.08);
  const ridge = (base, amp, seed) => { let d = `M0 ${h}`; for (let x = 0; x <= w; x += w / 12) d += ` L${x.toFixed(0)} ${(h * base - Math.abs(Math.sin(x / w * 6 + seed)) * h * amp - rnd(seed + x) * h * 0.03).toFixed(0)}`; return d + ` L${w} ${h} Z`; };
  const city = i % 3 === 1;
  let sky = '';
  if (city) { for (let k = 0; k < 18; k++) { const bw = w / 18, bh = h * (0.12 + rnd(k + 5) * 0.28); sky += `<rect x="${(k * bw).toFixed(0)}" y="${(h * 0.78 - bh).toFixed(0)}" width="${(bw * 0.86).toFixed(0)}" height="${bh.toFixed(0)}" fill="hsl(${h2},40%,8%)"/>`;
    for (let r = 0; r < 6; r++) if (rnd(k * 7 + r) > 0.55) sky += `<rect x="${(k * bw + bw * 0.3).toFixed(0)}" y="${(h * 0.78 - bh + 8 + r * bh / 7).toFixed(0)}" width="${(bw * 0.18).toFixed(1)}" height="${(bh / 16).toFixed(1)}" fill="hsl(${hue},90%,70%)" opacity=".7"/>`; } }
  const title = names[i % 10].toUpperCase();
  const fs = portrait ? Math.round(Math.min(w / 7, (w * 0.78) / (title.length * 0.78))) : 0;
  return `<svg xmlns="http://www.w3.org/2000/svg" width="${w}" height="${h}" viewBox="0 0 ${w} ${h}">
<defs><linearGradient id="sky" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="hsl(${h2},55%,10%)"/><stop offset=".55" stop-color="hsl(${hue},60%,32%)"/><stop offset="1" stop-color="hsl(${hue},70%,55%)"/></linearGradient>
<radialGradient id="sun"><stop offset="0" stop-color="hsl(${(hue + 20) % 360},100%,88%)"/><stop offset=".45" stop-color="hsl(${hue},95%,65%)" stop-opacity=".9"/><stop offset="1" stop-color="hsl(${hue},90%,50%)" stop-opacity="0"/></radialGradient>
<linearGradient id="fade" x1="0" y1="0" x2="0" y2="1"><stop offset=".5" stop-color="#000" stop-opacity="0"/><stop offset="1" stop-color="#000" stop-opacity=".75"/></linearGradient>
<filter id="n"><feTurbulence type="fractalNoise" baseFrequency=".9" numOctaves="2" stitchTiles="stitch"/><feColorMatrix values="0 0 0 0 1  0 0 0 0 1  0 0 0 0 1  0 0 0 .06 0"/></filter></defs>
<rect width="${w}" height="${h}" fill="url(#sky)"/>
<circle cx="${sunX}" cy="${sunY}" r="${sunR * 2.6}" fill="url(#sun)" opacity=".55"/><circle cx="${sunX}" cy="${sunY}" r="${sunR}" fill="hsl(${(hue + 25) % 360},100%,85%)" opacity=".92"/>
${city ? sky : `<path d="${ridge(0.72, 0.12, 1)}" fill="hsl(${h2},45%,18%)" opacity=".85"/>`}
<path d="${ridge(0.86, 0.08, 3)}" fill="hsl(${h2},50%,7%)"/>
<rect width="${w}" height="${h}" fill="url(#fade)"/><rect width="${w}" height="${h}" filter="url(#n)"/>
${portrait ? `<text x="${w / 2}" y="${h * 0.9}" text-anchor="middle" font-family="Helvetica, Arial, sans-serif" font-weight="800" font-size="${fs}" letter-spacing="${(fs * 0.08).toFixed(1)}" fill="#fff">${title}</text><text x="${w / 2}" y="${h * 0.9 - fs * 1.1}" text-anchor="middle" font-family="Helvetica, Arial, sans-serif" font-size="${Math.round(fs * 0.38)}" letter-spacing="3" fill="#fff" opacity=".75">A NEMESIS ORIGINAL</text>` : ''}
</svg>`;
}
const MIME = { '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8', '.html': 'text/html; charset=utf-8', '.png': 'image/png', '.svg': 'image/svg+xml', '.json': 'application/json', '.jpg': 'image/jpeg' };
function resolveStatic(pathname) {
  const rel = pathname === '/' ? 'index.html' : pathname.replace(/^\/+/, '');
  const file = path.resolve(WEB, rel);
  if (file !== WEB && !file.startsWith(WEB + path.sep)) return null;
  return file;
}
http.createServer((req, res) => {
  const u = new URL(req.url, 'http://x');
  const m = u.pathname.match(/^\/mock\/img\/(\d+)\/(\d+)\/(\d+)\.svg$/);
  if (m) { const [, i, w, h] = m.map(Number); const hue = hues[i % 10];
    res.writeHead(200, { 'content-type': 'image/svg+xml' });
    return res.end(art(i, w, h, hue)); }
  if (u.pathname.startsWith('/api/')) {
    const raw = [];
    req.on('data', (c) => raw.push(c));
    req.on('end', () => {
      let body = {};
      try { body = raw.length ? JSON.parse(Buffer.concat(raw).toString('utf8')) : {}; } catch (e) { body = {}; }
      res.setHeader('Cache-Control', 'no-store');
      if (req.method === 'POST' && u.pathname === '/api/config') {
        for (const [k, v] of Object.entries(body)) {
          if (v && typeof v === 'object' && !Array.isArray(v) && cfg[k] && typeof cfg[k] === 'object' && !Array.isArray(cfg[k])) Object.assign(cfg[k], v);
          else cfg[k] = v;
        }
        res.writeHead(200, { 'content-type': 'application/json' });
        return res.end(JSON.stringify(cfg));
      }
      let fn = routes[u.pathname];
      if (!fn && u.pathname.startsWith('/api/streams/')) fn = streamList;
      if (!fn && /^\/api\/title\/(movie|series)\/tt\d+$/.test(u.pathname)) fn = () => ({ ...item(2), type: 'movie', description: 'A title from the mock catalog.', genres: ['Drama'], online: true, download: { state: 'none' }, saved: false, watch: null });
      if (!fn && u.pathname === '/api/jobs' ) fn = () => ({ ok: true });
      if (!fn) fn = () => ({ ok: true, items: [], apps: [], buttons: [], streams: [] });
      let out;
      try { out = fn(u, body); } catch (e) { out = { error: e.message }; }
      res.writeHead(200, { 'content-type': 'application/json; charset=utf-8' });
      return res.end(JSON.stringify(out));
    });
    return;
  }
  const file = resolveStatic(u.pathname);
  if (!file || !fs.existsSync(file) || !fs.statSync(file).isFile()) { res.writeHead(404); return res.end('Not found'); }
  const ext = path.extname(file).toLowerCase();
  res.writeHead(200, { 'content-type': MIME[ext] || 'application/octet-stream', 'Cache-Control': 'no-store' });
  fs.createReadStream(file).pipe(res);
}).listen(PORT, () => console.log(`UI mock http://localhost:${PORT}`));
