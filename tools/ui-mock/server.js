const http = require('http'), fs = require('fs'), path = require('path');
const WEB = process.argv[2]; const PORT = +process.argv[3] || 8099;
const hues = [12, 205, 280, 150, 35, 330, 190, 260, 95, 0];
const names = ['Northern Lights','The Long Night','Paper Tigers','Silent Harbor','Glass Kingdom','Ember Road','Night Shift','Blue Hour','The Orchard','Static'];
const poster = (i, w = 300, h = 450) => `/mock/img/${i}/${w}/${h}.svg`;
const item = (i, type = i % 2 ? 'series' : 'movie') => ({ id: 'tt' + (1000000 + i), type, name: names[i % 10], year: 2015 + (i % 10), poster: poster(i), background: poster(i, 1280, 720), description: 'A quiet story about light, distance and the people who wait for each other through long winters.', rating: (6 + (i % 4) * 0.7).toFixed(1) });
const cfg = { streamProviders: process.env.MOCK_NO_SOURCE ? [] : ['https://example/manifest.json'], signedIn: true, accountEmail: 'Living room', quality: 'auto', player: 'exo', translationLanguage: 'ell', subtitleSources: ['eng', 'fra'], showSourceFallback: true, translationLanguages: { ell: 'Greek', eng: 'English', fra: 'French', deu: 'German' }, subSize: 100, subColor: '#ffffff', subBackground: 0, subOutline: true, audioLanguage: 'eng', audioOptions: { eng: 'English', ell: 'Greek' }, audioOrder: ['eng'], uiLanguage: 'en', uiZoom: 100, catalogRegion: 'GR', catalogLanguage: 'en-US', hasSources: true, autoOnlineSubs: true, seekSeconds: 10, introSkip: 'auto', streamRules: {}, contentRules: {}, myApps: [], downloadDir: '/storage/emulated/0/Nemesis', deviceCaps: 'Android TV · 4K HDR', localModel: null };
const routes = {
  '/api/screensaver': () => ({ slides: [0, 3, 4].map((i, n) => ({ ...item(i), label: ['Next: S02E04', 'S03E01', ''][n], kind: ['continue', 'upcoming', 'library'][n], release: Date.now() + 86400000, logo: null })) }),
  '/api/config': () => cfg,
  '/api/library': () => ({ library: [item(1), item(2)].map(m => ({ ...m, title: m.name, size: 2e9 })), jobs: [], progress: {}, notices: [], disk: { free: 4e10, total: 1.2e11 }, downloadDir: cfg.downloadDir, settings: cfg }),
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
  '/api/discover/filters': () => ({ catalogs: [{ type: 'movie', id: 'top', name: 'Popular', options: [], genres: [], years: false }] }),
  '/api/discover/page': (u) => { const skip = +u.searchParams.get('skip') || 0; return { items: Array.from({ length: 20 }, (_, j) => ({ ...item(skip + j), id: 'tt' + (2000000 + skip + j), name: names[(skip + j) % 10], type: 'movie' })), nextSkip: skip < 80 ? skip + 20 : 0 }; },
  '/api/server/add': () => ({ configured: true, signedIn: true, addresses: [], certificate: { address: 'Remote · 203.0.113.7:8443', fingerprint: '3F:A1:9C:00:7E:42:B8:D1:65:0A:9F:2C:11:E3:7B:54:C9:08:AE:61:F0:3D:92:47:BB:16:5E:C2:88:0D:74:39', subject: 'CN=nemesis', expires: Date.parse('2027-12-01') } }),
  '/api/categories': () => ({ categories: [{ id: 'c_reality', name: 'Reality', description: 'Storage, auctions, restoration, makeovers and competitions.', titles: ['tt1000001', 'tt1000003'], keywords: ['reality'] }, { id: 'c_speed', name: 'Speed', description: 'Cars, bikes, racing, builds and repairs.', titles: ['tt1000005'], keywords: [] }] }),
  '/api/categories/titles': () => ({ items: [{ id: 'tt1000001', name: names[1], type: 'movie', year: '2025' }, { id: 'tt1000003', name: names[3], type: 'series', year: '2021–' }] }),
  '/api/ai/config': () => ({ mode: 'fallback', localEnabled: false, localUrl: 'http://192.168.1.35:1234/v1', localModel: 'llama-krikri-8b-instruct@q4_k_m',
    providers: [{ id: 'p1', kind: 'deepseek', label: 'DeepSeek', model: '', enabled: true, hasKey: true, keyTail: 'a1b2', defaultModel: 'deepseek-chat' }],
    kinds: [{ id: 'deepseek', label: 'DeepSeek', model: 'deepseek-chat', baseUrl: 'https://api.deepseek.com/v1', keyUrl: 'https://platform.deepseek.com' }, { id: 'custom', label: 'Own server (OpenAI-compatible)', model: '', baseUrl: 'http://192.168.1.10:1234/v1', keyUrl: '' }] }),
  '/api/update': () => ({ current: '6.1.0', latest: '6.1.0' }),
  '/api/apps': () => ({ apps: [], hidden: [] }),
  '/api/local': () => ({ libraries: [], items: [] }),
  '/api/remote': () => ({ enabled: false }),
  '/api/sources/aiostreams': () => ({ example: 'https://aiostreams.elfhosted.com/', url: 'https://aiostreams.elfhosted.com/', qr: process.env.MOCK_QR || null }),
};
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
http.createServer((req, res) => {
  const u = new URL(req.url, 'http://x');
  const m = u.pathname.match(/^\/mock\/img\/(\d+)\/(\d+)\/(\d+)\.svg$/);
  if (m) { const [, i, w, h] = m.map(Number); const hue = hues[i % 10];
    res.writeHead(200, { 'content-type': 'image/svg+xml' });
    return res.end(art(i, w, h, hue)); }
  if (u.pathname.startsWith('/api/')) {
    const f = routes[u.pathname]; res.writeHead(200, { 'content-type': 'application/json' });
    return res.end(JSON.stringify(f ? f(u) : {}));
  }
  const file = path.join(WEB, u.pathname === '/' ? 'index.html' : u.pathname);
  if (!file.startsWith(WEB) || !fs.existsSync(file)) { res.writeHead(404); return res.end(); }
  const ext = path.extname(file); res.writeHead(200, { 'content-type': { '.js': 'text/javascript', '.css': 'text/css', '.html': 'text/html', '.png': 'image/png' }[ext] || 'application/octet-stream' });
  fs.createReadStream(file).pipe(res);
}).listen(PORT);
