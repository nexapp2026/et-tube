// Any advert or Premium offer while songs follow each other by themselves? node ads.js <playwright-core> <none|app> <video id> <songs>
const fs = require('fs'), path = require('path');
const { chromium } = require(process.argv[2]); const variant = process.argv[3], id = process.argv[4], songs = +process.argv[5];
const kt = fs.readFileSync(path.join(__dirname, '../../app/src/main/java/com/nexapp/ettube/MainActivity.kt'), 'utf8');
const get = n => kt.match(new RegExp('private val ' + n + ' = """([\\s\\S]*?)"""'))[1];
const ads = /(^|\.)(doubleclick\.net|googlesyndication\.com|googleadservices\.com|adservice\.google\.com)$/;
(async () => {
  const b = await chromium.launch({ channel: 'msedge', headless: true, args: ['--autoplay-policy=no-user-gesture-required', '--mute-audio'] });
  const c = await b.newContext({ viewport: { width: 412, height: 800 }, isMobile: true, hasTouch: true, locale: 'fr-FR',
    userAgent: 'Mozilla/5.0 (Linux; Android 16; SM-S936B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/' + b.version().split('.')[0] + '.0.0.0 Mobile Safari/537.36' });
  await c.addInitScript('window.ETJ={ev:function(s){if(/ad skipped/.test(s))window.__skips=(window.__skips||0)+1}};');
  if (variant === 'app') { await c.route(u => ads.test(u.hostname), x => x.fulfill({ status: 200, contentType: 'text/plain', body: '' })); await c.addInitScript(get('pageScript')); }
  // Every 50 ms: an advert in the player, and any offer on screen.
  await c.addInitScript(`window.__ad=0;window.__offers={};setInterval(function(){
    if(document.querySelector('.ad-showing,.ad-interrupting'))window.__ad+=50;
    document.querySelectorAll('ytmusic-mealbar-promo-renderer,ytmusic-statement-banner-renderer,ytmusic-popup-container tp-yt-paper-dialog,ytmusic-popup-container tp-yt-iron-dropdown,ytmusic-upsell-dialog-renderer,[class*=promo]').forEach(function(e){var r=e.getBoundingClientRect();if(r.width>40&&r.height>20&&getComputedStyle(e).visibility!='hidden')window.__offers[e.tagName+'.'+String(e.className).slice(0,40)+': '+e.innerText.replace(/\\s+/g,' ').slice(0,90)]=1})},50);`);
  const p = await c.newPage(); await p.goto('https://music.youtube.com/watch?v=' + id, { waitUntil: 'load', timeout: 40000 });
  if (variant === 'app') await p.addStyleTag({ content: get('wideScreenCss') });
  const seen = [];
  for (let i = 0; i < songs; i++) {
    let s; for (let k = 0; k < 400; k++) { s = await p.evaluate(() => { const v = document.querySelector('video'), m = document.getElementById('movie_player'); return { id: m && m.getVideoData && m.getVideoData().video_id, t: v ? v.currentTime : 0, d: v ? v.duration : 0, ad: !!document.querySelector('.ad-showing') }; }); if (!s.ad && s.t > 1.5 && seen.indexOf(s.id) < 0) break; await p.waitForTimeout(150); }
    if (seen.indexOf(s.id) >= 0) { console.log('did not move on after', JSON.stringify(s), await p.evaluate(() => { const v = document.querySelector('video'), m = document.getElementById('movie_player'); return JSON.stringify({ paused: v.paused, ended: v.ended, ready: v.readyState, state: m.getPlayerState(), loop: v.loop, url: location.href, text: document.querySelector('ytmusic-player-controls').innerText.slice(0, 80) }); })); break; }
    seen.push(s.id); if (i < songs - 1) await p.evaluate(() => { /* fast forward: far jumps hang in this browser */ clearInterval(window.__ff); window.__ff = setInterval(() => { const v = document.querySelector('video'); if (v && v.currentTime > 2 && !document.querySelector('.ad-showing')) v.playbackRate = 12; }, 100); });
  }
  console.log(variant, id, 'songs', seen.length, JSON.stringify(await p.evaluate(() => ({ adMs: window.__ad, skips: window.__skips || 0, offers: Object.keys(window.__offers) }))));
  await b.close();
})().catch(e => { console.log('failed', String(e).slice(0, 200)); process.exit(1); });
