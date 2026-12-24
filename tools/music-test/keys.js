// The steering wheel's commands inside the pages: does "next" / "prev" really change the channel, the video, the song?
// The same call the app makes (window.__etMedia), with the page script taken straight out of MainActivity.kt.
// Signed out, muted, the three pages side by side (about a minute).   node tools/music-test/keys.js [live|tube|music ...]
const fs = require('fs'), path = require('path');
const { chromium } = require(process.env.PLAYWRIGHT_CORE || 'D:/.claude/plans/E.T-Iptv/node_modules/playwright-core');
const kt = fs.readFileSync(path.join(__dirname, '../../app/src/main/java/com/nexapp/ettube/MainActivity.kt'), 'utf8');
const script = kt.match(/private val pageScript = """([\s\S]*?)"""/)[1];
const PAGES = {
  live: { name: 'channels', url: 'https://et-tube.pages.dev/live.html?play=Euronews', steps: ['next', 'next', 'prev', 'pause', 'play'] },
  tube: { name: 'YouTube', url: 'https://m.youtube.com/watch?v=kJQP7kiw5Fk', steps: ['next', 'prev', 'pause', 'play'] },
  music: { name: 'YouTube Music', url: 'https://music.youtube.com/watch?v=kJQP7kiw5Fk', steps: ['next', 'next', 'prev', 'pause', 'play'] }
};
const now = () => {
  const mp = document.getElementById('movie_player'), d = mp && mp.getVideoData && mp.getVideoData(), v = document.querySelector('video');
  const t = document.getElementById('title');
  return { what: d && d.video_id ? d.video_id + ' ' + (d.title || '').slice(0, 30) : t ? t.textContent : '?', at: v ? +v.currentTime.toFixed(1) : -1, paused: v ? v.paused : null };
};
(async () => {
  const b = await chromium.launch({ channel: 'msedge', headless: true, args: ['--autoplay-policy=no-user-gesture-required', '--mute-audio'] });
  let bad = 0;
  await Promise.all((process.argv.length > 2 ? process.argv.slice(2) : Object.keys(PAGES)).map(async k => {
    const P = PAGES[k], out = [];
    const c = await b.newContext({ viewport: { width: 1015, height: 413 }, isMobile: true, hasTouch: true, locale: 'fr-FR',
      userAgent: 'Mozilla/5.0 (Linux; Android 16; SM-S936B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/' + b.version().split('.')[0] + '.0.0.0 Mobile Safari/537.36' });
    await c.addInitScript('window.ETJ={ev:function(){},meta:function(){},last:function(){return ""}};');
    await c.addInitScript(script);
    const p = await c.newPage();
    try {
      await p.goto(P.url, { waitUntil: 'domcontentloaded', timeout: 40000 });
      await p.waitForFunction(() => { const v = document.querySelector('video'); return v && v.currentTime > 0.5; }, null, { timeout: 25000 }).catch(() => out.push('  (nothing was playing after 25 s)'));
      let was = await p.evaluate(now); out.push('  start: ' + JSON.stringify(was));
      for (const s of P.steps) {
        // "prev" later than five seconds into a song goes back to its start, as on every player: ask for it early.
        if (s === 'prev') await p.evaluate(() => { const v = document.querySelector('video'); if (v && v.currentTime > 5 && document.getElementById('movie_player')) v.currentTime = 1; });
        await p.evaluate(x => window.__etMedia(x), s);
        const want = s === 'next' || s === 'prev' ? 'change' : s;
        // Asked again and again from here: between two videos YouTube's player throws errors for a moment, that is not a "no".
        const t0 = Date.now(); let ok = false, last = '';
        while (!ok && Date.now() - t0 < 15000) {
          const n = await p.evaluate(now).catch(e => { last = String(e).split('\n')[0].slice(0, 90); return null; });
          ok = !!n && (want === 'change' ? n.what.split(' ')[0] !== was.what.split(' ')[0] || (k === 'live' && n.what !== was.what) : want === 'pause' ? n.paused === true : n.paused === false);
          if (!ok) await p.waitForTimeout(200);
        }
        const took = ((Date.now() - t0) / 1000).toFixed(1) + 's' + (last ? ' (error on the way: ' + last + ')' : '');
        await p.waitForTimeout(1500);
        was = await p.evaluate(now); if (!ok) bad++;
        out.push('  ' + (ok ? 'PASS ' : 'FAIL ') + s + ' in ' + took + ' -> ' + JSON.stringify(was));
      }
    } catch (e) { bad++; out.push('  FAIL ' + String(e).slice(0, 200)); }
    console.log(P.name + '\n' + out.join('\n'));
    await c.close();
  }));
  await b.close(); console.log(bad ? bad + ' FAILED' : 'ALL GOOD'); process.exit(bad ? 1 : 0);
})();
