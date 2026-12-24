// Checks of the REAL pages before they go up: sizes of the home page, and that the channels page still answers touches.
const http = require('http'), fs = require('fs'), path = require('path'), os = require('os');
const { chromium } = require(process.env.PLAYWRIGHT_CORE || 'D:/.claude/plans/E.T-Iptv/node_modules/playwright-core');
const SITE = path.resolve(__dirname, '..', '..', 'site');
const TYPES = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8', '.png': 'image/png', '.jpg': 'image/jpeg', '.webp': 'image/webp', '.svg': 'image/svg+xml' };
const OUT = path.join(os.tmpdir(), 'et-tube-look'); fs.mkdirSync(OUT, { recursive: true });
(async () => {
  const server = http.createServer((req, res) => {
    const u = decodeURIComponent(req.url.split('?')[0]);
    const f = [path.join(SITE, u), path.join(SITE, u + '.html')].find(x => x.startsWith(SITE) && fs.existsSync(x) && !fs.statSync(x).isDirectory());
    if (!f) { res.writeHead(404); res.end('no'); return; }
    res.writeHead(200, { 'Content-Type': TYPES[path.extname(f).toLowerCase()] || 'application/octet-stream' }); fs.createReadStream(f).pipe(res);
  });
  await new Promise(r => server.listen(0, '127.0.0.1', r));
  const base = 'http://127.0.0.1:' + server.address().port;
  const browser = await chromium.launch({ channel: 'msedge', headless: true, args: ['--mute-audio'] });
  let fails = 0; const fail = m => { fails++; console.log('   FAIL ' + m); };
  const sizes = [['car-Kona', 1015, 413, 1.5], ['car-lab', 1384, 551, 1], ['phone', 411, 831, 2], ['phone-tall', 411, 915, 2], ['phone-small', 360, 640, 2], ['phone-on-side', 805, 411, 2], ['tablet', 800, 1200, 1]];
  for (const [name, w, h, s] of sizes) {
    const ctx = await browser.newContext({ viewport: { width: w, height: h }, deviceScaleFactor: s, hasTouch: true, locale: 'he-IL' });
    const p = await ctx.newPage(); const bad = [];
    p.on('pageerror', e => bad.push('error: ' + e.message)); p.on('response', r => { if (r.status() >= 400) bad.push(r.status() + ' ' + r.url()); });
    await p.goto(base + '/home.html', { waitUntil: 'networkidle' }); await p.waitForTimeout(300);
    const m = await p.evaluate(() => {
      const de = document.documentElement, R = e => e.getBoundingClientRect();
      const cards = [].map.call(document.querySelectorAll('.g'), c => { const r = R(c), b = R(c.querySelector('b')), i = R(c.querySelector('i'));
        return { x: Math.round(r.left), y: Math.round(r.top), w: Math.round(r.width), h: Math.round(r.height), nameOut: Math.round(Math.max(r.left - b.left, b.right - r.right)), picOut: Math.round(Math.max(r.left - i.left, i.right - r.right, r.top - i.top)), href: c.getAttribute('href') }; });
      const favs = [].filter.call(document.querySelectorAll('#fav a'), a => a.offsetParent);
      return { slidesDown: de.scrollHeight - innerHeight, slidesSide: de.scrollWidth - innerWidth, favShown: favs.length, lastFavBottom: Math.round(Math.max.apply(null, favs.map(a => R(a).bottom))), favH: Math.round(R(favs[0]).height), cards };
    });
    await p.screenshot({ path: path.join(OUT, 'chk-home-' + name + '.png') });
    const upright = w < h, row = m.cards.every(c => c.y === m.cards[0].y);
    console.log(name, w + 'x' + h, 'slidesDown=' + m.slidesDown, 'slidesSide=' + m.slidesSide, 'favs=' + m.favShown, 'favH=' + m.favH, 'lastFavBottom=' + m.lastFavBottom,
      'cards=' + m.cards.map(c => c.w + 'x' + c.h + '@' + c.x + ',' + c.y).join(' '), bad.join(' | ') || 'clean');
    if (!row) fail('the three cards are not in one row');
    if (m.slidesSide > 0) fail('page slides sideways');
    if (m.slidesDown > 0 && name !== 'tablet') fail('page slides down by ' + m.slidesDown);
    m.cards.forEach(c => { if (c.nameOut > 0) fail('a name is wider than its card by ' + c.nameOut); });
    if (m.cards[0].href !== '/live' || m.cards[1].href !== 'https://music.youtube.com/' || m.cards[2].href !== 'https://m.youtube.com/feed/library') fail('card addresses changed');
    if (m.favShown !== (upright ? 8 : 7)) fail('wrong number of channels: ' + m.favShown);
    if (upright && !(m.cards[0].x > m.cards[1].x && m.cards[1].x > m.cards[2].x)) fail('order is not television, music, library from the right');
    if (bad.length) fail(bad.join(' | '));
    await ctx.close();
  }
  // The channels page: a touch on a channel opens the player, back closes it, the filter pills still filter.
  for (const [name, w, h] of [['car-Kona', 1015, 413], ['phone', 411, 831]]) {
    const ctx = await browser.newContext({ viewport: { width: w, height: h }, deviceScaleFactor: 1.5, hasTouch: true, locale: 'he-IL' });
    const p = await ctx.newPage(); const bad = [];
    p.on('pageerror', e => bad.push('error: ' + e.message));
    await p.goto(base + '/live.html', { waitUntil: 'networkidle' }); await p.waitForTimeout(300);
    const all = await p.locator('#grid .ch').count();
    const pills = await p.locator('.pill').count();
    let filtered = -1, pillText = '';
    if (pills > 1) { pillText = (await p.locator('.pill').nth(1).textContent()).trim(); await p.locator('.pill').nth(1).tap(); await p.waitForTimeout(250); filtered = await p.locator('#grid .ch').count(); await p.locator('.pill').nth(0).tap(); await p.waitForTimeout(250); }
    const back = await p.locator('#grid .ch').count();
    const first = (await p.locator('#grid .ch .n').first().textContent()).trim();
    await p.locator('#grid .ch').first().tap(); await p.waitForTimeout(name === 'car-Kona' ? 6000 : 1200);
    const st = await p.evaluate(() => { const v = document.querySelector('#stage video'); return { playing: document.body.classList.contains('playing'), stage: getComputedStyle(document.getElementById('stage')).display, t: v ? +v.currentTime.toFixed(1) : -1, w: v ? v.videoWidth : 0, muted: v ? v.muted : null }; });
    await p.screenshot({ path: path.join(OUT, 'chk-live-play-' + name + '.png') });
    await p.goBack(); await p.waitForTimeout(500);
    const after = await p.evaluate(() => document.body.classList.contains('playing'));
    console.log('channels page', name, 'channels=' + all, 'pills=' + pills, '"' + pillText + '" shows ' + filtered, 'back to ' + back, '| touched "' + first + '":', JSON.stringify(st), 'after back playing=' + after, bad.join(' | ') || 'clean');
    // As many plates as the list itself holds (the number was written here once, and the list has grown since).
    const listed = await p.evaluate(() => (typeof ALL !== 'undefined' ? ALL.length : -1));
    if (all !== listed || all < 30) fail('channels shown: ' + all + ' of ' + listed);
    if (!(filtered > 0 && filtered < all) || back !== all) fail('filter pills do not filter');
    if (!st.playing || st.stage !== 'block') fail('a touch on a channel did not open the player');
    if (after) fail('back did not close the player');
    if (bad.length) fail(bad.join(' | '));
    await ctx.close();
  }
  await browser.close(); console.log('pictures in ' + OUT); server.close();
  console.log(fails ? 'FAILS: ' + fails : 'ALL GOOD');
})().catch(e => { console.error(e); process.exit(1); });
