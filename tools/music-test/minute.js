// Does a song go on after its first minute (normal speed)? node minute.js <playwright-core> <none|app> <page address> [headed]
const fs = require('fs'), path = require('path');
const { chromium } = require(process.argv[2]); const [, , , variant, url, headed] = process.argv;
const kt = fs.readFileSync(path.join(__dirname, '../../app/src/main/java/com/nexapp/ettube/MainActivity.kt'), 'utf8');
const code = kt.match(/private val pageScript = """([\s\S]*?)"""/)[1];
const ads = /(^|\.)(doubleclick\.net|googlesyndication\.com|googleadservices\.com|adservice\.google\.com)$/;
(async () => {
  const b = await chromium.launch({ channel: 'msedge', headless: !headed, args: ['--window-position=-4000,-4000', '--disable-backgrounding-occluded-windows', '--autoplay-policy=no-user-gesture-required', '--mute-audio'] });
  const c = await b.newContext({ viewport: { width: 412, height: 800 }, isMobile: true, hasTouch: true, locale: 'fr-FR',
    userAgent: 'Mozilla/5.0 (Linux; Android 16; SM-S936B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/' + b.version().split('.')[0] + '.0.0.0 Mobile Safari/537.36' });
  await c.addInitScript('window.ETJ={ev:function(){}};');
  if (variant === 'app') { await c.route(u => ads.test(u.hostname), x => x.fulfill({ status: 200, contentType: 'text/plain', body: '' })); await c.addInitScript(code); }
  const p = await c.newPage(); const bad = {}; p.on('response', r => { if (/googlevideo/.test(r.url()) && r.status() >= 400) bad[r.status()] = (bad[r.status()] || 0) + 1; });
  await p.goto(url, { waitUntil: 'load', timeout: 40000 }); const log = [];
  for (let i = 0; i < 9; i++) { await p.waitForTimeout(10000); log.push(await p.evaluate(() => { const v = document.querySelector('video'); return (document.querySelector('.ad-showing') ? 'AD' : '') + Math.round(v.currentTime) + '/' + (v.buffered.length ? Math.round(v.buffered.end(v.buffered.length - 1)) : 0); })); }
  console.log(variant, headed ? 'window' : 'headless', url.slice(8), 'time/loaded:', log.join(' '), JSON.stringify(bad)); await b.close();
})().catch(e => console.log('failed', variant, url, String(e).slice(0, 150)));
