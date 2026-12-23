// The channels page in full screen: does the picture cover the whole screen, on the car and on a phone?
//   node tools/look-test/channels-full.js          one channel of each kind, every screen
//   node tools/look-test/channels-full.js --all    also opens every channel once (about five minutes)
// Serves site/ from this PC. Only the channels' own pictures come from outside. No sound.
const http = require('http'), fs = require('fs'), path = require('path'), os = require('os');
const { chromium } = require(process.env.PLAYWRIGHT_CORE || 'D:/.claude/plans/E.T-Iptv/node_modules/playwright-core');
const SITE = path.resolve(__dirname, '..', '..', 'site');
const OUT = path.join(os.tmpdir(), 'et-tube-look'); fs.mkdirSync(OUT, { recursive: true });
const TYPES = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8', '.png': 'image/png', '.jpg': 'image/jpeg', '.webp': 'image/webp', '.svg': 'image/svg+xml' };
const ALLCH = process.argv.includes('--all');
let fails = 0; const fail = m => { fails++; console.log('   FAIL ' + m); };

// What is on the screen right now, measured inside the page.
const look = () => {
  const R = e => { const r = e.getBoundingClientRect(); return [Math.round(r.left), Math.round(r.top), Math.round(r.width), Math.round(r.height)]; };
  const stage = document.getElementById('stage'), screen = document.getElementById('screen'), bar = document.getElementById('bar');
  const v = screen.querySelector('video'), f = screen.querySelector('iframe'), n = v || f;
  return { view: [innerWidth, innerHeight], playing: document.body.classList.contains('playing'), full: document.fullscreenElement ? document.fullscreenElement.id || document.fullscreenElement.tagName : null,
    stage: R(stage), screen: R(screen), picture: n ? R(n) : null, kind: v ? 'video' : f ? 'frame' : null, fit: v ? getComputedStyle(v).objectFit : null,
    frames: v ? v.videoWidth + 'x' + v.videoHeight : null, t: v ? +v.currentTime.toFixed(1) : null, paused: v ? v.paused : null,
    barShown: +getComputedStyle(bar).opacity > 0.5, mode: stage.className, title: document.getElementById('title').textContent, msg: document.getElementById('msg').textContent };
};
const covers = (box, view, slack) => box && Math.abs(box[0]) <= slack && Math.abs(box[1]) <= slack && Math.abs(box[2] - view[0]) <= slack && Math.abs(box[3] - view[1]) <= slack;
// Waits until the channel really shows moving pictures.
async function moving(p, seconds) {
  let a = null;
  for (let i = 0; i < seconds * 2; i++) {
    const s = await p.evaluate(look);
    if (s.kind === 'frame') return s;                        // a player inside a frame cannot be looked into
    if (s.frames && s.frames !== '0x0' && s.t > 0) { if (a !== null && s.t > a) return s; a = s.t; }
    await p.waitForTimeout(500);
  }
  return null;
}
async function tapChannel(p, name) { await p.locator('#grid .ch', { hasText: name }).first().tap(); }

(async () => {
  const server = http.createServer((req, res) => {
    const u = decodeURIComponent(req.url.split('?')[0]);
    const f = [path.join(SITE, u), path.join(SITE, u + '.html')].find(x => x.startsWith(SITE) && fs.existsSync(x) && !fs.statSync(x).isDirectory());
    if (!f) { res.writeHead(404); res.end('no'); return; }
    res.writeHead(200, { 'Content-Type': TYPES[path.extname(f).toLowerCase()] || 'application/octet-stream' }); fs.createReadStream(f).pipe(res);
  });
  await new Promise(r => server.listen(0, '127.0.0.1', r));
  const base = 'http://127.0.0.1:' + server.address().port;
  const browser = await chromium.launch({ channel: 'msedge', headless: true, args: ['--mute-audio', '--autoplay-policy=no-user-gesture-required'] });
  const open = async (w, h) => { const ctx = await browser.newContext({ viewport: { width: w, height: h }, deviceScaleFactor: 1.5, hasTouch: true, locale: 'he-IL' });
    const p = await ctx.newPage(); p.bad = []; p.on('pageerror', e => p.bad.push('error: ' + e.message));
    await p.goto(base + '/live.html', { waitUntil: 'networkidle' }); await p.waitForTimeout(300); return p; };

  // 1. Wide screens: a touch on a channel goes to full screen and the picture covers everything.
  for (const [name, w, h] of [['car (Kona)', 1015, 413], ['phone on its side (S25+)', 891, 411], ['phone on its side (A55)', 832, 384]]) {
    const p = await open(w, h);
    for (const [kind, ch] of [['own player', 'ערוץ 13'], ['Dailymotion', 'CNEWS']]) {
      await tapChannel(p, ch);
      const s = await moving(p, 25);
      if (!s) { fail(name + ', ' + ch + ': no moving picture after 25 s'); await p.goBack(); await p.waitForTimeout(600); continue; }
      const slack = s.kind === 'frame' ? 2 : 1;
      console.log(name, w + 'x' + h, '|', ch, '(' + kind + ')', '| full screen: ' + s.full, '| picture ' + s.picture.join(','), s.fit ? '| ' + s.fit : '', s.frames ? '| ' + s.frames + ' t=' + s.t : '');
      if (s.full !== 'stage') fail(name + ', ' + ch + ': the page did not go to full screen');
      if (!covers(s.stage, s.view, 0) || !covers(s.screen, s.view, 0)) fail(name + ', ' + ch + ': the player does not cover the screen ' + s.screen.join(','));
      if (!covers(s.picture, s.view, slack)) fail(name + ', ' + ch + ': the picture does not cover the screen ' + s.picture.join(','));
      if (s.kind === 'video' && s.fit !== 'fill') fail(name + ', ' + ch + ': picture mode is ' + s.fit + ', not the whole screen');
      if (kind === 'own player') {
        await p.waitForTimeout(5600);                         // the buttons leave the picture by themselves
        const q = await p.evaluate(look); if (q.barShown) fail(name + ': the buttons stayed over the picture');
        await p.screenshot({ path: path.join(OUT, 'channel-full-' + name.replace(/[^a-z0-9]+/gi, '-') + '.png') });
        await p.evaluate(() => window.etLive('next'));        // the steering wheel's "next"
        const n = await moving(p, 25);
        if (!n) fail(name + ': the next channel showed no picture'); else {
          console.log('   next channel: ' + n.title + ' | full screen: ' + n.full + ' | picture ' + n.picture.join(','));
          if (n.full !== 'stage' || !covers(n.picture, n.view, 1)) fail(name + ': after "next" the picture no longer covers the screen');
        }
      }
      await p.goBack(); await p.waitForTimeout(700);
      const b = await p.evaluate(look);
      if (b.playing || b.full) fail(name + ', ' + ch + ': back did not close the player (playing=' + b.playing + ', full=' + b.full + ')');
    }
    if (p.bad.length) fail(name + ': ' + p.bad.join(' | '));
    await p.context().close();
  }

  // 2. A phone held upright: the whole picture, under the buttons, nothing cut. Then the phone is turned.
  {
    const p = await open(411, 831);
    await tapChannel(p, 'ערוץ 13');
    let s = await moving(p, 25);
    if (!s) fail('phone upright: no moving picture'); else {
      console.log('phone upright 411x831 | ערוץ 13 | full screen: ' + s.full + ' | picture ' + s.picture.join(',') + ' | ' + s.fit + ' | buttons shown: ' + s.barShown);
      if (s.picture[0] !== 0 || s.picture[2] !== 411 || s.picture[1] < 58 || s.picture[1] + s.picture[3] > 831) fail('phone upright: the picture is not inside the screen ' + s.picture.join(','));
      if (s.fit !== 'contain') fail('phone upright: the picture is ' + s.fit + ', it must be whole');
      if (!s.barShown) fail('phone upright: the buttons are hidden');
      await p.screenshot({ path: path.join(OUT, 'channel-phone-upright.png') });
      await p.setViewportSize({ width: 832, height: 384 }); await p.waitForTimeout(1200);
      s = await p.evaluate(look);
      console.log('   turned to 832x384 | picture ' + s.picture.join(',') + ' | ' + s.fit + ' | still playing: ' + (s.paused === false));
      if (!covers(s.picture, s.view, 1) || s.fit !== 'fill') fail('phone turned: the picture does not cover the screen ' + s.picture.join(',') + ' ' + s.fit);
      await p.waitForTimeout(5200);                           // the buttons go away; a touch on the picture asks for full screen
      await p.touchscreen.tap(416, 200); await p.waitForTimeout(900);
      s = await p.evaluate(look);
      console.log('   a touch on the picture | full screen: ' + s.full + ' | picture ' + s.picture.join(','));
      if (s.full !== 'stage' || !covers(s.picture, s.view, 1)) fail('phone turned: a touch did not bring full screen');
      await p.screenshot({ path: path.join(OUT, 'channel-phone-turned.png') });
    }
    if (p.bad.length) fail('phone: ' + p.bad.join(' | '));
    await p.context().close();
  }

  // 3. Every channel once, on the car's size: does it show a picture, and does it cover the screen?
  if (ALLCH) {
    const p = await open(1015, 413);
    const names = await p.evaluate(() => ZAP.map(c => [c.name, c.kind || 'hls']));
    const dead = [];
    await tapChannel(p, names[0][0]);
    for (let i = 0; i < names.length; i++) {
      if (i) await p.evaluate(k => { play(ZAP[k]); }, i);
      const s = await moving(p, 30);
      const ok = s && covers(s.picture, s.view, 2);
      console.log('   ' + (ok ? 'ok  ' : 'FAIL') + ' ' + (i + 1) + '/' + names.length + ' ' + names[i][0] + (s ? ' ' + (s.frames || 'frame') + ' picture ' + s.picture.join(',') : ' no picture after 30 s'));
      if (!ok) dead.push(names[i][0]);
    }
    console.log('every channel: ' + (names.length - dead.length) + ' of ' + names.length + ' show a picture that covers the screen' + (dead.length ? ' | not: ' + dead.join(', ') : ''));
    if (dead.length) fails += dead.length;
    await p.context().close();
  }
  await browser.close(); server.close(); console.log('pictures in ' + OUT);
  console.log(fails ? 'FAILS: ' + fails : 'ALL GOOD');
})().catch(e => { console.error(e); process.exit(1); });
