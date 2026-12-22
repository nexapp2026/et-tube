// Real touches on the wide (car) song page of music.youtube.com. node touch.js <playwright-core> <WxH> <video id> <folder for pictures>
const fs = require('fs'), path = require('path');
const { chromium } = require(process.argv[2]); const [w, h] = process.argv[3].split('x').map(Number), id = process.argv[4], out = process.argv[5];
const kt = fs.readFileSync(path.join(__dirname, '../../app/src/main/java/com/nexapp/ettube/MainActivity.kt'), 'utf8');
const get = n => kt.match(new RegExp('private val ' + n + ' = """([\\s\\S]*?)"""'))[1];
(async () => {
  const b = await chromium.launch({ channel: 'msedge', headless: true, args: ['--autoplay-policy=no-user-gesture-required', '--mute-audio'] });
  const c = await b.newContext({ viewport: { width: w, height: h }, isMobile: true, hasTouch: true, locale: process.env.LANG_TEST || 'he-IL',
    userAgent: 'Mozilla/5.0 (Linux; Android 16; SM-S936B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/' + b.version().split('.')[0] + '.0.0.0 Mobile Safari/537.36' });
  await c.addInitScript('window.ETJ={ev:function(){}};'); await c.addInitScript(get('pageScript'));
  const p = await c.newPage(); await p.goto('https://music.youtube.com/watch?v=' + id, { waitUntil: 'load', timeout: 40000 });
  await p.addStyleTag({ content: get('wideScreenCss') }); await p.waitForTimeout(6000);
  const st = () => p.evaluate(() => { const v = document.querySelector('video'), pp = document.querySelector('ytmusic-player-page');
    const r = s => { const e = document.querySelector(s); if (!e) return null; const q = e.getBoundingClientRect(); return [q.x, q.y, q.width, q.height].map(Math.round).join(','); };
    return JSON.stringify({ url: location.pathname + location.search.slice(0, 14), t: Math.round(v.currentTime), paused: v.paused, open: pp.hasAttribute('player-page-open'), full: pp.hasAttribute('player-fullscreened'), size: v.videoWidth + 'x' + v.videoHeight, video: r('video'), play: r('ytmusic-player-controls #play-pause-button'), bar: r('ytmusic-player-controls #progress-bar') }); });
  const tap = async (name, sel, fx = 0.5) => { const e = await p.evaluate(s => { const x = document.querySelector(s); if (!x) return null; const r = x.getBoundingClientRect(); return [r.x, r.y, r.width, r.height]; }, sel);
    if (!e) { console.log(name, 'NOT FOUND'); return; } await p.touchscreen.tap(e[0] + e[2] * fx, e[1] + e[3] / 2); await p.waitForTimeout(2500); console.log(name, await st()); };
  console.log('start', await st()); await p.screenshot({ path: path.join(out, 'touch-' + w + '-' + id + '.png') });
  const C = 'ytmusic-player-controls#player-controls ';
  await tap('pause', C + '#play-pause-button'); await tap('play', C + '#play-pause-button'); await tap('seek', C + '#progress-bar', 0.5);
  await tap('next', C + '.next-button'); await tap('previous', C + '.previous-button');
  await tap('collapse', '#main-panel #collapse-button'); await p.screenshot({ path: path.join(out, 'closed-' + w + '-' + id + '.png') });
  await b.close();
})();
