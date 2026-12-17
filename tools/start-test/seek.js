// Jumping inside a video: how long until the picture moves again. node seek.js <playwright-core path> <none|app|path of another MainActivity.kt> [direct]
const fs = require('fs'), path = require('path');
const { chromium, devices } = require(process.argv[2]);
const which = process.argv[3];
const kt = which === 'none' ? '' : fs.readFileSync(which === 'app' ? path.join(__dirname, '../../app/src/main/java/com/nexapp/ettube/MainActivity.kt') : which, 'utf8');
const app = kt ? kt.match(/private val pageScript = """([\s\S]*?)"""/)[1] : '';
(async () => {
  const b = await chromium.launch({ channel: 'msedge', headless: true, args: ['--autoplay-policy=no-user-gesture-required', '--mute-audio'] });
  const ctx = await b.newContext({ ...devices['Galaxy S9+'], viewport: { width: 412, height: 860 }, locale: 'he-IL' });
  if (app) await ctx.addInitScript(app);
  const p = await ctx.newPage();
  for (const w of ['music video 2026', 'cooking', 'שירים חדשים']) {
    await p.goto('https://m.youtube.com/results?search_query=' + encodeURIComponent(w)); await p.waitForTimeout(4000);
    const l = p.locator('ytm-video-with-context-renderer a[href*="/watch?v="]').first();
    if (process.argv[4]) await p.goto(new URL(await l.getAttribute('href'), 'https://m.youtube.com').href); else await l.evaluate(e => e.click());
    const ready = `(function(){var v=document.querySelector('video.html5-main-video');return !!v&&!document.querySelector('.ad-showing')&&v.readyState>2&&v.currentTime>0.3&&location.pathname==='/watch'})()`;
    let t = Date.now(); while (Date.now() - t < 60000 && !(await p.evaluate(ready).catch(() => 0))) await p.waitForTimeout(50);
    const line = ['start ' + (Date.now() - t)]; await p.waitForTimeout(3000);
    for (const f of [0.3, 0.6, 0.1, 0.97]) {
      await p.evaluate(`(function(){var v=document.querySelector('video.html5-main-video');window.__s=v.duration*${f};document.getElementById('movie_player').seekTo(window.__s,true)})()`);
      t = Date.now(); let s = '';
      while (Date.now() - t < 30000) { s = await p.evaluate(`(function(){var v=document.querySelector('video.html5-main-video');return (Math.abs(v.currentTime-window.__s)<60&&v.currentTime>window.__s+0.2&&v.readyState>2?'OK ':'')+(document.querySelector('.ad-showing')?'AD ':'')+v.currentTime.toFixed(1)+'/'+(v.duration|0)+' rs='+v.readyState})()`); if (s[0] === 'O') break; await p.waitForTimeout(50); }
      line.push(f + ': ' + (Date.now() - t) + ' ms' + (s[0] === 'O' ? '' : ' STUCK ' + s)); await p.waitForTimeout(1500);
    }
    console.log(which.slice(-10), process.argv[4] || 'tap', w, '|', line.join(' | '));
  }
  await b.close();
})();
