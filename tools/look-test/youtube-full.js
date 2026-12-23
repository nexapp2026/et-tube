// What does YouTube's full screen look like with the app's own rules? (phone turned on its side, and the car)
//   node tools/look-test/youtube-full.js [videoId]
const fs = require('fs'), path = require('path'), os = require('os');
const { chromium } = require(process.env.PLAYWRIGHT_CORE || 'D:/.claude/plans/E.T-Iptv/node_modules/playwright-core');
const kt = fs.readFileSync(path.resolve(__dirname, '..', '..', 'app/src/main/java/com/nexapp/ettube/MainActivity.kt'), 'utf8');
const raw = name => { const a = kt.indexOf('private val ' + name + ' = """'); const s = kt.indexOf('"""', a) + 3; return kt.slice(s, kt.indexOf('"""', s)); };
const CSS = raw('wideScreenCss'), SCRIPT = raw('pageScript');
const VID = process.argv[2] || 'aqz-KE-bpKQ';
const UA = 'Mozilla/5.0 (Linux; Android 15; SM-S936B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36';
const look = () => {
  const v = document.querySelector('video.html5-main-video'); if (!v) return { noVideo: true };
  const f = document.fullscreenElement, tag = e => e.tagName.toLowerCase() + (e.id ? '#' + e.id : '') + (e.className && typeof e.className === 'string' ? '.' + e.className.trim().split(/\s+/).slice(0, 3).join('.') : '');
  const chain = []; for (let e = v; e; e = e.parentElement) { const c = getComputedStyle(e), r = e.getBoundingClientRect();
    chain.push((e === f ? 'FULL> ' : '') + tag(e) + ' ' + Math.round(r.width) + 'x' + Math.round(r.height) + '@' + Math.round(r.left) + ',' + Math.round(r.top) + ' pos=' + c.position + ' ov=' + c.overflow + (c.contain !== 'none' ? ' contain=' + c.contain : '') + (c.transform !== 'none' ? ' transform' : '') + (c.containerType && c.containerType !== 'normal' ? ' container=' + c.containerType : '') + (e === v ? ' fit=' + c.objectFit : '')); }
  return { view: innerWidth + 'x' + innerHeight, html: document.documentElement.className, full: f ? tag(f) : null, video: v.videoWidth + 'x' + v.videoHeight, t: +v.currentTime.toFixed(1), chain };
};
const OUT = path.join(os.tmpdir(), 'et-tube-look'); fs.mkdirSync(OUT, { recursive: true });
(async () => {
  const browser = await chromium.launch({ channel: 'msedge', headless: true, args: ['--mute-audio', '--autoplay-policy=no-user-gesture-required'] });
  for (const [name, w, h, w2, h2] of [['phone: full screen upright, then turned', 384, 700, 800, 338], ['car: full screen on the wide screen', 1015, 413, 0, 0]]) {
    const ctx = await browser.newContext({ viewport: { width: w, height: h }, deviceScaleFactor: 2, hasTouch: true, isMobile: true, userAgent: UA, locale: 'he-IL' });
    await ctx.addInitScript({ content: 'window.ETJ = { ev: function(){}, last: function(){ return ""; }, meta: function(){} };\n' + SCRIPT +
      ';(function(){ var put = function(){ if (document.getElementById("ettube-css") || !document.documentElement) return; var s = document.createElement("style"); s.id = "ettube-css"; s.textContent = ' + JSON.stringify(CSS) + '; (document.head || document.documentElement).appendChild(s); }; put(); document.addEventListener("DOMContentLoaded", put); setInterval(put, 500); })();' });
    const p = await ctx.newPage();
    await p.goto('https://m.youtube.com/watch?v=' + VID, { waitUntil: 'domcontentloaded', timeout: 60000 });
    await p.waitForSelector('video.html5-main-video', { timeout: 30000 }).catch(() => {});
    await p.waitForTimeout(4000);
    console.log('\n=== ' + name + ' | url ' + p.url().slice(0, 60));
    let s = await p.evaluate(look); console.log('on the page:', JSON.stringify({ view: s.view, html: s.html, video: s.video, t: s.t, boxes: (s.chain || []).slice(0, 5).map(x => x.split(' pos=')[0]) }));
    // the site's own full screen button: touch the picture to show the controls, then the button
    const box = await p.locator('#player-container-id').boundingBox().catch(() => null);
    if (box) { await p.touchscreen.tap(box.x + box.width / 2, box.y + box.height / 2); await p.waitForTimeout(600); }
    const btn = p.locator('button.fullscreen-icon, .fullscreen-icon, button[aria-label*="מסך מלא"], button[aria-label*="ull screen"], button[aria-label*="ullscreen"]').first();
    let how = 'button';
    if (await btn.count()) { await btn.tap({ timeout: 3000, force: true }).catch(e => { how = 'button failed: ' + e.message.split('\n')[0]; }); } else how = 'no button found';
    await p.waitForTimeout(1500);
    if (!(await p.evaluate(() => !!document.fullscreenElement))) { how += ' -> asked #player-container-id myself'; await p.evaluate(() => document.querySelector('#player-container-id').requestFullscreen()).catch(e => { how += ' (' + e.message + ')'; }); await p.waitForTimeout(1500); }
    console.log('full screen by:', how);
    s = await p.evaluate(look); console.log(JSON.stringify(s, null, 1));
    await p.screenshot({ path: path.join(OUT, 'yt-full-' + (w2 ? 'phone-upright' : 'car') + '.png') });
    if (w2) { await p.setViewportSize({ width: w2, height: h2 }); await p.waitForTimeout(1500);
      s = await p.evaluate(look); console.log('--- after turning the phone:'); console.log(JSON.stringify(s, null, 1));
      await p.screenshot({ path: path.join(OUT, 'yt-full-phone-turned.png') }); }
    await p.evaluate(() => document.exitFullscreen()).catch(() => {}); await p.waitForTimeout(1200);
    s = await p.evaluate(look); console.log('--- back on the page:', JSON.stringify({ view: s.view, html: s.html, full: s.full, boxes: (s.chain || []).slice(0, 5).map(x => x.split(' pos=')[0]) }));
    await ctx.close();
  }
  await browser.close(); console.log('pictures in ' + OUT);
})().catch(e => { console.error(e); process.exit(1); });
