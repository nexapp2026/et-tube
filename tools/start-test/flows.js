// The other ways to reach a video: one given video several times, the end of a video (next one by itself),
// the "next" button of the car, a playlist, a start time, full screen. node flows.js <playwright-core path> [video id]
const fs = require('fs'), path = require('path');
const { chromium, devices } = require(process.argv[2]);
const kt = fs.readFileSync(process.env.KT || path.join(__dirname, '../../app/src/main/java/com/nexapp/ettube/MainActivity.kt'), 'utf8');
const app = kt.match(/private val pageScript = """([\s\S]*?)"""/)[1];
(async () => {
  const b = await chromium.launch({ channel: 'msedge', headless: true, args: ['--autoplay-policy=no-user-gesture-required', '--mute-audio'] });
  const ctx = await b.newContext({ ...devices['Galaxy S9+'], viewport: { width: 1200, height: 480 }, locale: 'he-IL' });
  await ctx.addInitScript('window.ETJ = { ev: s => console.log("ETJ " + s) };');
  await ctx.addInitScript(app);
  const p = await ctx.newPage(); const t0 = Date.now();
  p.on('console', m => { if (/^ETJ js (start|ad|video (error|stalled|ended))/.test(m.text())) console.log('   ', Date.now() - t0, m.text()); });
  const st = async n => console.log(n, Date.now() - t0, await p.evaluate(`(function(){var v=document.querySelector('video.html5-main-video'),m=document.getElementById('movie_player'),d=m&&m.getVideoData?m.getVideoData():{};
    return JSON.stringify({url:location.pathname+location.search,playing:d.video_id,title:(d.title||'').slice(0,40),t:v&&+v.currentTime.toFixed(1),dur:v&&v.duration|0,paused:v&&v.paused,rs:v&&v.readyState,size:v&&v.videoWidth+'x'+v.videoHeight,full:!!document.fullscreenElement,ad:!!document.querySelector('.ad-showing'),state:m&&m.getPlayerState&&m.getPlayerState(),list:m&&m.getPlaylistId&&m.getPlaylistId(),err:(document.querySelector('.ytp-error')||{}).innerText})})()`));
  const tap = async href => p.evaluate(h => { const a = document.querySelector('ytm-video-with-context-renderer a[href*="/watch?v="]'); a.href = h; a.data = null; a.click(); }, href);
  const list = async w => { await p.goto('https://m.youtube.com/results?search_query=' + encodeURIComponent(w)); await p.waitForTimeout(4000); };
  if (process.argv[3]) for (let i = 0; i < 3; i++) {
    await list(process.argv[4] || process.argv[3]);
    const ok = await p.evaluate(x => { const a = document.querySelector('a[href*="/watch?v=' + x + '"]'); if (a) a.click(); return !!a; }, process.argv[3]);
    console.log('tapped', ok); for (const w of [1500, 1500, 3000, 6000]) { await p.waitForTimeout(w); await st('video'); }
    await p.screenshot({ path: path.join(__dirname, 'x' + i + '.png') });
  } else {
    await list('music video 2026');
    await p.locator('ytm-video-with-context-renderer a[href*="/watch?v="]').first().evaluate(e => e.click());
    await p.waitForTimeout(5000); await st('first');
    const box = await p.locator('#movie_player').boundingBox();
    await p.evaluate(`document.addEventListener('click', function f(e){ e.stopImmediatePropagation(); e.preventDefault(); document.removeEventListener('click', f, true); document.getElementById('player-container-id').requestFullscreen(); }, true)`);
    await p.mouse.click(box.x + 200, box.y + 100); await p.waitForTimeout(1500); await st('full screen');
    await p.evaluate(`window.__etMedia('next')`); await p.waitForTimeout(5000); await st('after the next button');
    await p.evaluate(`(function(){var v=document.querySelector('video.html5-main-video');v.currentTime=v.duration-2})()`);
    for (const w of [4000, 6000, 6000]) { await p.waitForTimeout(w); await st('after the end'); }
    await p.evaluate('document.exitFullscreen().catch(function(){})');
    await p.evaluate(`window.__etMedia('prev')`); await p.waitForTimeout(500); await p.evaluate(`window.__etMedia('prev')`); await p.waitForTimeout(6000); await st('after the previous button');
    await p.goto('https://m.youtube.com/playlist?list=PLFgquLnL59alCl_2TQvOiD5Vgm1hCaGSI'); await p.waitForTimeout(4000);
    const n = await p.evaluate(`(function(){var a=[].slice.call(document.querySelectorAll('a[href*="/watch?v="]'));if(a[0])a[0].click();return a.length})()`);
    await p.waitForTimeout(5000); await st('playlist (' + n + ')');
    await p.evaluate(`window.__etMedia('next')`); await p.waitForTimeout(5000); await st('playlist next');
  }
  await b.close();
})();
