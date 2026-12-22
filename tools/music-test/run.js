// The real music.youtube.com with the app's own page script and styles (run on the PC, not in the cloud).
// node run.js <playwright-core path> <none|app> <phone|WxH> <songs> [folder for pictures]
const fs = require('fs'), path = require('path');
const { chromium } = require(process.argv[2]);
const variant = process.argv[3] || 'app', size = process.argv[4] || 'phone', songs = +(process.argv[5] || 3), shots = process.argv[6];
const kt = fs.readFileSync(path.join(__dirname, '../../app/src/main/java/com/nexapp/ettube/MainActivity.kt'), 'utf8');
const app = kt.match(/private val pageScript = """([\s\S]*?)"""/)[1];
const css = kt.match(/private val wideScreenCss = """([\s\S]*?)"""/)[1];
const ads = /(^|\.)(doubleclick\.net|googlesyndication\.com|googleadservices\.com|adservice\.google\.com)$/;
const view = size === 'phone' ? { width: 412, height: 800 } : { width: +size.split('x')[0], height: +size.split('x')[1] };
const state = `(function(){var v=document.querySelector('video'),p=document.getElementById('movie_player'),b=document.querySelector('ytmusic-player-bar');
  var d={};try{d=p.getVideoData()}catch(e){}
  return {url:location.href.slice(0,90),id:d.video_id,title:d.title,t:v?+v.currentTime.toFixed(1):null,dur:v?Math.round(v.duration):null,paused:v?v.paused:null,muted:v?v.muted:null,
   ad:!!document.querySelector('.ad-showing,.ad-interrupting'),bar:b?b.innerText.replace(/\\s+/g,' ').slice(0,80):null}})()`;
(async () => {
  const b = await chromium.launch({ channel: 'msedge', headless: true, args: ['--autoplay-policy=no-user-gesture-required', '--mute-audio'] });
  const ctx = await b.newContext({ viewport: view, deviceScaleFactor: 1, isMobile: true, hasTouch: true, locale: process.env.LANG_TEST || 'he-IL',
    userAgent: 'Mozilla/5.0 (Linux; Android 16; SM-S936B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/' + b.version().split('.')[0] + '.0.0.0 Mobile Safari/537.36' });
  if (variant !== 'none') await ctx.route(u => ads.test(u.hostname), x => x.fulfill({ status: 200, contentType: 'text/plain', body: '' }));
  await ctx.addInitScript('window.ETJ = { ev: s => console.log("ETJ " + s) };');
  if (variant !== 'none') await ctx.addInitScript(app);
  const page = await ctx.newPage(); let n = 0;
  const pic = async name => { if (shots) await page.screenshot({ path: path.join(shots, variant + '-' + size + '-' + (n++) + '-' + name + '.png') }).catch(e => console.log('no picture', name)); };
  const style = () => variant === 'none' ? 0 : page.addStyleTag({ content: css }).catch(() => {});
  page.on('console', m => { const t = m.text(); if (/^ETJ/.test(t) && !/tick/.test(t)) console.log('   ', t); });
  page.on('pageerror', e => console.log('   page error', String(e).slice(0, 150)));
  page.on('response', async x => { if (!/youtubei\/v1\/player/.test(x.url())) return; let s = ''; try { s = await x.text(); } catch (e) {}
    console.log('    player answer', x.status(), 'ads:', ['adPlacements', 'adSlots', 'playerAds'].filter(k => s.includes('"' + k + '"')).join('+') || 'none', (s.match(/"playabilityStatus":\s*\{\s*"status":\s*"(\w+)"/) || [])[1]); });
  await page.goto('https://music.youtube.com/', { waitUntil: 'load', timeout: 60000 }); await style();
  await page.waitForTimeout(6000); console.log('home', await page.evaluate(state)); await pic('home');
  const words = ['omer adam', 'jean jacques goldman', 'ishay ribo', 'celine dion', 'eyal golan'];
  for (let i = 0; i < songs; i++) {
    await page.goto('https://music.youtube.com/search?q=' + encodeURIComponent(words[i % 5]), { waitUntil: 'load', timeout: 60000 }); await style();
    await page.waitForTimeout(5000); if (!i) await pic('search');
    const t0 = Date.now();
    const how = await page.evaluate(`(function(){var a=[].slice.call(document.querySelectorAll('ytmusic-responsive-list-item-renderer a[href*="watch?v="], ytmusic-card-shelf-renderer a[href*="watch?v="], a[href*="watch?v="]'))[0];if(!a)return 'no song';a.click();return a.href})()`);
    console.log('tap', words[i % 5], how);
    let first = 0, sawAd = 0;
    for (let k = 0; k < 120; k++) { const s = await page.evaluate(state).catch(() => ({})); if (s.ad) sawAd++; if (!first && !s.ad && s.t > 0.3 && !s.paused) { first = Date.now() - t0; } if (first && Date.now() - t0 > first + 5000) break; await page.waitForTimeout(250); }
    console.log('song', i, 'starts after', first, 'ms, samples with an ad', sawAd, await page.evaluate(state)); await pic('song' + i);
    for (const c of ['next', 'next', 'prev', 'pause', 'play']) { if (variant === 'none') break;
      await page.evaluate(`window.__etMedia('${c}')`); await page.waitForTimeout(3500); const s = await page.evaluate(state); console.log('  key', c, s.id, 't=' + s.t, 'paused=' + s.paused, 'ad=' + s.ad); }
  }
  await b.close();
})();
