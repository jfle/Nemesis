const http = require('http'), fs = require('fs'), path = require('path');
const WEB = process.argv[2]; const PORT = +process.argv[3] || 8099;
const hues = [12, 205, 280, 150, 35, 330, 190, 260, 95, 0];
const names = ['Northern Lights','The Long Night','Paper Tigers','Silent Harbor','Glass Kingdom','Ember Road','Night Shift','Blue Hour','The Orchard','Static'];
const poster = (i, w = 300, h = 450) => `/mock/img/${i}/${w}/${h}.svg`;
const item = (i, type = i % 2 ? 'series' : 'movie') => ({ id: 'tt' + (1000000 + i), type, name: names[i % 10], year: 2015 + (i % 10), poster: poster(i), background: poster(i, 1280, 720), description: 'A quiet story about light, distance and the people who wait for each other through long winters.', rating: (6 + (i % 4) * 0.7).toFixed(1) });
const cfg = { streamProviders: ['https://example/manifest.json'], signedIn: true, accountEmail: 'Living room', quality: 'auto', player: 'exo', translationLanguage: 'ell', subtitleSources: ['eng', 'fra'], showSourceFallback: true, translationLanguages: { ell: 'Greek', eng: 'English', fra: 'French', deu: 'German' }, subSize: 100, subColor: '#ffffff', subBackground: 0, subOutline: true, audioLanguage: 'eng', audioOptions: { eng: 'English', ell: 'Greek' }, audioOrder: ['eng'], uiLanguage: 'en', uiZoom: 100, catalogRegion: 'GR', catalogLanguage: 'en-US', hasSources: true, autoOnlineSubs: true, seekSeconds: 10, introSkip: 'auto', streamRules: {}, contentRules: {}, myApps: [], downloadDir: '/storage/emulated/0/Nemesis', deviceCaps: 'Android TV · 4K HDR', localModel: null };
const routes = {
  '/api/config': () => cfg,
  '/api/library': () => ({ library: [item(1), item(2)].map(m => ({ ...m, title: m.name, size: 2e9 })), jobs: [], progress: {}, notices: [], disk: { free: 4e10, total: 1.2e11 }, downloadDir: cfg.downloadDir, settings: cfg }),
  '/api/continue': () => ({ items: [0, 3, 5, 7].map(i => ({ ...item(i), poster: poster(i, 640, 360), label: i % 2 ? 'S2 · E4' : '42 min left', epTitle: i % 2 ? 'The Crossing' : '', pct: 20 + i * 9, next: 'tt' + (1000000 + i) + ':2:4' })) }),
  '/api/discover': () => ({ rows: [['Popular movies', 0], ['Popular series', 1], ['New on streaming', 2]].map(([title, k]) => ({ title, items: Array.from({ length: 12 }, (_, j) => item(j + k * 3)) })) }),
  '/api/account-library': () => ({ signedIn: true, items: Array.from({ length: 10 }, (_, j) => ({ ...item(j), status: ['watched', 'progress', 'new'][j % 3], pct: 40, lastWatched: Date.now() - j * 1e7 })) }),
  '/api/server/status': () => ({ configured: true, signedIn: true, server: 'Nemesis (Home Assistant)', profile: 'My Profile', pendingChanges: 0, lastError: null, skippedTitles: 2, addresses: [{ id: 'a1', label: 'Home network · 192.168.1.20', kind: 'lan', current: false, state: 'unreachable' }, { id: 'a3', label: 'Remote · myhome.dyndns.org:8443', kind: 'remote', pinned: true, current: true, state: 'ok' }, { id: 'a2', label: 'Home Assistant Cloud', kind: 'cloud', current: false, state: 'untested' }], pairing: null }),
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
  '/api/discover/filters': () => ({ catalogs: [{ type: 'movie', id: 'top', name: 'Popular', options: [], genres: [], years: false }] }),
  '/api/discover/page': (u) => { const skip = +u.searchParams.get('skip') || 0; return { items: Array.from({ length: 20 }, (_, j) => ({ ...item(skip + j), id: 'tt' + (2000000 + skip + j), name: 'Film ' + (skip + j + 1), type: 'movie' })), nextSkip: skip < 80 ? skip + 20 : 0 }; },
  '/api/server/add': () => ({ configured: true, signedIn: true, addresses: [], certificate: { address: 'Remote · 203.0.113.7:8443', fingerprint: '3F:A1:9C:00:7E:42:B8:D1:65:0A:9F:2C:11:E3:7B:54:C9:08:AE:61:F0:3D:92:47:BB:16:5E:C2:88:0D:74:39', subject: 'CN=nemesis', expires: Date.parse('2027-12-01') } }),
  '/api/categories': () => ({ categories: [] }),
  '/api/ai/config': () => ({ mode: 'fallback', providers: [], localUrl: '', localModel: '' }),
  '/api/update': () => ({ current: '5.5.0', latest: '5.5.0' }),
  '/api/apps': () => ({ apps: [], hidden: [] }),
  '/api/local': () => ({ libraries: [], items: [] }),
  '/api/remote': () => ({ enabled: false }),
};
http.createServer((req, res) => {
  const u = new URL(req.url, 'http://x');
  const m = u.pathname.match(/^\/mock\/img\/(\d+)\/(\d+)\/(\d+)\.svg$/);
  if (m) { const [, i, w, h] = m.map(Number); const hue = hues[i % 10];
    res.writeHead(200, { 'content-type': 'image/svg+xml' });
    return res.end(`<svg xmlns="http://www.w3.org/2000/svg" width="${w}" height="${h}" viewBox="0 0 ${w} ${h}"><defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="hsl(${hue},60%,38%)"/><stop offset="1" stop-color="hsl(${(hue + 50) % 360},55%,12%)"/></linearGradient><radialGradient id="r" cx=".7" cy=".3" r=".6"><stop offset="0" stop-color="hsla(${hue},90%,75%,.55)"/><stop offset="1" stop-color="transparent"/></radialGradient></defs><rect width="100%" height="100%" fill="url(#g)"/><rect width="100%" height="100%" fill="url(#r)"/><text x="8%" y="88%" font-family="Georgia,serif" font-size="${Math.round(w / 9)}" fill="rgba(255,255,255,.92)">${names[i % 10]}</text></svg>`); }
  if (u.pathname.startsWith('/api/')) {
    const f = routes[u.pathname]; res.writeHead(200, { 'content-type': 'application/json' });
    return res.end(JSON.stringify(f ? f(u) : {}));
  }
  const file = path.join(WEB, u.pathname === '/' ? 'index.html' : u.pathname);
  if (!file.startsWith(WEB) || !fs.existsSync(file)) { res.writeHead(404); return res.end(); }
  const ext = path.extname(file); res.writeHead(200, { 'content-type': { '.js': 'text/javascript', '.css': 'text/css', '.html': 'text/html', '.png': 'image/png' }[ext] || 'application/octet-stream' });
  fs.createReadStream(file).pipe(res);
}).listen(PORT);
