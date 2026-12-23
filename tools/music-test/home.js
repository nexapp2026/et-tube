// Do touches work on the first page of music.youtube.com, phone held upright or car screen?
// node home.js <playwright-core> <none|app> <WxH> <folder for pictures> [page address]
const fs = require('fs'), path = require('path');
const { chromium } = require(process.argv[2]); const variant = process.argv[3], [w, h] = process.argv[4].split('x').map(Number), out = process.argv[5];
const url = process.argv[6] || 'https://music.youtube.com/';
const kt = fs.readFileSync(path.join(__dirname, '../../app/src/main/java/com/nexapp/ettube/MainActivity.kt'), 'utf8');
const get = n => kt.match(new RegExp('private val ' + n + ' = """([\\s\\S]*?)"""'))[1];
const ads = /(^|\.)(doubleclick\.net|googlesyndication\.com|googleadservices\.com|adservice\.google\.com)$/;
(async () => {
  const b = await chromium.launch({ channel: 'msedge', headless: true, args: ['--autoplay-policy=no-user-gesture-required', '--mute-audio'] });
  const c = await b.newContext({ viewport: { width: w, height: h }, isMobile: true, hasTouch: true, locale: process.env.LANG_TEST || 'he-IL',
    userAgent: 'Mozilla/5.0 (Linux; Android 16; SM-S936B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/' + b.version().split('.')[0] + '.0.0.0 Mobile Safari/537.36' });
  await c.addInitScript('window.ETJ={ev:function(s){(window.__ev=window.__ev||[]).push(s)}};');
  if (variant === 'app') { await c.route(u => ads.test(u.hostname), x => x.fulfill({ status: 200, contentType: 'text/plain', body: '' })); await c.addInitScript(get('pageScript')); }
  const p = await c.newPage(); const errs = []; p.on('pageerror', e => errs.push(String(e).slice(0, 160)));
  await p.goto(url, { waitUntil: 'load', timeout: 40000 });
  if (variant === 'app') await p.addStyleTag({ content: get('wideScreenCss') });
  await p.waitForTimeout(7000);
  const look = () => p.evaluate(() => {
    const box = e => { const r = e.getBoundingClientRect(); return [r.x, r.y, r.width, r.height].map(Math.round).join(','); };
    const name = e => e ? e.tagName.toLowerCase() + (e.id ? '#' + e.id : '') + (typeof e.className === 'string' && e.className ? '.' + e.className.trim().split(/\s+/).slice(0, 2).join('.') : '') : 'nothing';
    const grid = {}; for (let y = 0.08; y < 1; y += 0.12) for (let x = 0.15; x < 1; x += 0.35) { const n = name(document.elementFromPoint(innerWidth * x, innerHeight * y)); grid[n] = (grid[n] || 0) + 1; }
    const cover = [].slice.call(document.querySelectorAll('tp-yt-iron-overlay-backdrop, tp-yt-paper-dialog, ytmusic-popup-container > *, [class*=backdrop], [class*=scrim], [class*=overlay]'))
      .filter(e => { const r = e.getBoundingClientRect(), s = getComputedStyle(e); return r.width >= innerWidth * 0.9 && r.height >= innerHeight * 0.6 && s.display !== 'none' && s.visibility !== 'hidden' && s.pointerEvents !== 'none'; })
      .map(e => name(e) + ' ' + box(e) + ' z=' + getComputedStyle(e).zIndex + ' op=' + getComputedStyle(e).opacity);
    const hidden = [].slice.call(document.querySelectorAll('ytmusic-mealbar-promo-renderer, ytmusic-statement-banner-renderer, ytmusic-upsell-dialog-renderer'))
      .map(e => name(e) + ' in ' + name(e.parentElement) + '/' + name(e.parentElement && e.parentElement.parentElement) + ': ' + (e.textContent || '').replace(/\s+/g, ' ').slice(0, 70));
    const dialogs = [].slice.call(document.querySelectorAll('tp-yt-paper-dialog, tp-yt-iron-dropdown, dialog'))
      .map(e => name(e) + ' ' + box(e) + ' display=' + getComputedStyle(e).display + ' hidden=' + e.hasAttribute('aria-hidden') + ' kids=' + [].slice.call(e.children).map(name).join('+') + ': ' + (e.innerText || '').replace(/\s+/g, ' ').slice(0, 80));
    return { url: location.pathname + location.search.slice(0, 20), size: innerWidth + 'x' + innerHeight, grid, cover, hidden, dialogs,
      bodyStyle: (document.body.getAttribute('style') || '') + ' | overflow=' + getComputedStyle(document.body).overflow + ' pe=' + getComputedStyle(document.body).pointerEvents,
      app: (document.querySelector('ytmusic-app') || {}).tagName || 'no ytmusic-app', links: document.querySelectorAll('a[href*="watch?v="], a[href*="browse/"], a[href*="playlist?list="]').length,
      video: (function(){ const v = document.querySelector('video'); return v ? 't=' + Math.round(v.currentTime) + ' paused=' + v.paused : 'none'; })() };
  });
  console.log(variant, w + 'x' + h, 'start', JSON.stringify(await look(), null, 1));
  await p.screenshot({ path: path.join(out, 'home-' + variant + '-' + w + '.png') });
  // A real finger on the first few things that should answer.
  const tap = async (label, sel) => {
    const e = await p.evaluate(s => { const all = [].slice.call(document.querySelectorAll(s)); const x = all.filter(q => { const r = q.getBoundingClientRect(); return r.width > 20 && r.height > 20 && r.y > 60 && r.y + r.height < innerHeight - 70 && r.x >= 0 && r.x + r.width <= innerWidth; })[0]; if (!x) return null; const r = x.getBoundingClientRect(); const top = document.elementFromPoint(r.x + r.width / 2, r.y + r.height / 2); return { at: [r.x + r.width / 2, r.y + r.height / 2], text: (x.innerText || x.getAttribute('aria-label') || x.getAttribute('title') || '').replace(/\s+/g, ' ').slice(0, 40), top: top ? top.tagName.toLowerCase() + '.' + String(top.className).slice(0, 30) : 'nothing', inside: !!top && (x.contains(top) || top.contains(x)) }; }, sel);
    if (!e) { console.log(label, 'NOT FOUND'); return; }
    const before = await p.evaluate(() => location.href + '|' + (document.querySelector('video') ? document.querySelector('video').paused : 'x') + '|' + document.querySelectorAll('tp-yt-iron-dropdown:not([aria-hidden]), tp-yt-paper-dialog:not([aria-hidden])').length);
    await p.touchscreen.tap(e.at[0], e.at[1]); await p.waitForTimeout(3500);
    const after = await p.evaluate(() => location.href + '|' + (document.querySelector('video') ? document.querySelector('video').paused : 'x') + '|' + document.querySelectorAll('tp-yt-iron-dropdown:not([aria-hidden]), tp-yt-paper-dialog:not([aria-hidden])').length);
    console.log(label, JSON.stringify(e), before === after ? 'NOTHING HAPPENED' : 'answered: ' + after.slice(25, 110));
  };
  await tap('chip', 'ytmusic-chip-cloud-chip-renderer a, ytmusic-chip-cloud-chip-renderer');
  await p.screenshot({ path: path.join(out, 'home-' + variant + '-' + w + '-2.png') });
  await tap('song', 'ytmusic-responsive-list-item-renderer, ytmusic-two-row-item-renderer a, ytmusic-two-row-item-renderer');
  await p.waitForTimeout(3000);
  console.log(variant, 'end', JSON.stringify(await look(), null, 1));
  await p.screenshot({ path: path.join(out, 'home-' + variant + '-' + w + '-3.png') });
  console.log('page errors', errs.length, errs.slice(0, 4), 'journal', JSON.stringify(await p.evaluate(() => (window.__ev || []).slice(0, 12))));
  await b.close();
})().catch(e => { console.log('failed', String(e).slice(0, 300)); process.exit(1); });
