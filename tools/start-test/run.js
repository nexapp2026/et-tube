// How long from the tap to a moving picture, on the real m.youtube.com (run on the PC, not in the cloud).
// node run.js <playwright-core path> <variants, comma separated> <rounds> [channel]
//   none = the site untouched, app = the page script as it is in MainActivity.kt, or a .js file added to it.
const fs = require('fs'), path = require('path');
const { chromium, devices } = require(process.argv[2]);
const variants = (process.argv[3] || 'none,app').split(',');
const rounds = +(process.argv[4] || 1);
const kt = fs.readFileSync(path.join(__dirname, '../../app/src/main/java/com/nexapp/ettube/MainActivity.kt'), 'utf8');
const app = kt.match(/private val pageScript = """([\s\S]*?)"""/)[1];
const code = v => v === 'none' ? '' : v === 'app' ? app : app + '\n' + fs.readFileSync(v, 'utf8');
const ads = /(^|\.)(doubleclick\.net|googlesyndication\.com|googleadservices\.com|adservice\.google\.com)$/;

const probe = `(function(){
  window.__t = { log: [] };
  var T0 = performance.now();
  try { var sv = JSON.parse(sessionStorage.getItem('__tap') || 'null'); if (sv) { T0 = performance.now() - (Date.now() - sv.at); window.__want = sv.id; } } catch (e) {}
  window.__reset = function(){ T0 = performance.now(); window.__t = { log: [] }; };
  var last = '';
  setInterval(function(){
    var v = document.querySelector('video.html5-main-video') || document.querySelector('video'); if (!v) return;
    var p = document.getElementById('movie_player');
    var ad = !!(p && /ad-showing|ad-interrupting/.test(p.className));
    var b = v.buffered.length ? v.buffered.end(v.buffered.length-1) : 0;
    var s = (ad?'AD ':'') + (v.paused?'paused':'play') + ' rs=' + v.readyState + ' moving=' + (v.currentTime>0.05) + ' buf=' + (b>0);
    if (s !== last) { last = s; window.__t.log.push(Math.round(performance.now()-T0) + ' ' + s); }
    if (!ad && !v.paused && v.currentTime > 0.05 && v.readyState > 2 && !window.__t.first && (!window.__want || location.href.indexOf(window.__want) > 0))
      window.__t.first = Math.round(performance.now()-T0);
  }, 25);
})();`;

(async () => {
  const out = {};
  for (let r = 0; r < rounds; r++) for (const v of variants) {
    const b = await chromium.launch({ channel: process.argv[5] || 'msedge', headless: true, args: ['--autoplay-policy=no-user-gesture-required', '--mute-audio'] });
    const ctx = await b.newContext({ ...devices['Galaxy S9+'], viewport: { width: 412, height: 860 }, locale: 'he-IL',
      userAgent: 'Mozilla/5.0 (Linux; Android 16; SM-S936B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/' + b.version().split('.')[0] + '.0.0.0 Mobile Safari/537.36' });
    if (v !== 'none') await ctx.route(u => ads.test(u.hostname), x => x.fulfill({ status: 200, contentType: 'text/plain', body: '' }));
    await ctx.addInitScript('window.ETJ = { ev: s => console.log("ETJ " + s) };');
    await ctx.addInitScript(probe);
    if (v !== 'none') await ctx.addInitScript(code(v));
    const page = await ctx.newPage();
    if (process.env.V) page.on('console', m => { if (/^ETJ js start/.test(m.text())) console.log('    ', m.text()); });
    // As the owner does it: a list of videos, a tap on one of them, back, a tap on the next.
    const words = (process.env.WORDS || 'music video 2026,cooking').split(',');
    for (const w of words) {
      for (let n = 0; n < +(process.env.TAPS || 4); n++) {
        await page.goto('https://m.youtube.com/results?search_query=' + encodeURIComponent(w), { waitUntil: 'load', timeout: 45000 }).catch(() => {});
        await page.waitForTimeout(4000);
        const net = []; let t0 = Date.now();
        const onr = async x => { const u = x.url(); if (!/googlevideo\.com\/|youtubei\/v1\/(player|next)|get_watch/.test(u)) return;
          const at = Date.now() - t0; let body = Buffer.alloc(0); try { body = await x.body(); } catch (e) {}
          const txt = body.length < 3e6 && /youtubei/.test(u) ? body.toString() : '';
          net.push(at + ' ' + u.replace(/^https:\/\/([^/?]+)([^?]*).*/, (m, h, p) => /googlevideo/.test(h) ? 'media' : p.slice(-12)) + ' ' + x.status() + ' ' + body.length +
            (txt ? ' ads=' + ['adPlacements', 'adSlots', 'playerAds', 'adBreakHeartbeatParams'].filter(k => txt.includes('"' + k + '"')).join('+') : '')); };
        page.on('response', onr);
        let res = {};
        try {
          const links = page.locator('ytm-video-with-context-renderer a[href*="/watch?v="], ytm-compact-video-renderer a[href*="/watch?v="]');
          const link = links.nth(n * 2); await link.scrollIntoViewIfNeeded({ timeout: 8000 });
          const id = ((await link.getAttribute('href')).match(/v=([^&]+)/) || [])[1];
          await page.waitForTimeout(800);
          await page.evaluate(x => { window.__want = x; sessionStorage.setItem('__tap', JSON.stringify({ at: Date.now(), id: x })); window.__reset(); }, id); t0 = Date.now();
          await link.evaluate(e => e.click());
          for (let i = 0; i < 450 && !(await page.evaluate('window.__t && window.__t.first').catch(() => 0)); i++) await page.waitForTimeout(100);
          res = await page.evaluate('({first: window.__t.first, log: window.__t.log})'); res.id = id;
        } catch (e) { res = { err: String(e).slice(0, 160) }; }
        page.off('response', onr);
        (out[v] = out[v] || []).push(res.first || 99999);
        console.log('#' + r, v, res.id, 'FIRST=' + res.first, res.err || '');
        if (process.env.V) console.log('   ', (res.log || []).join(' | '), '\n   ', net.slice(0, 16).join(' | '));
        await page.waitForTimeout(2000);
      }
    }
    await b.close();
  }
  for (const v in out) { const s = out[v].slice().sort((a, b) => a - b); console.log(v, 'median', s[s.length >> 1], 'all', out[v].join(' ')); }
})();
