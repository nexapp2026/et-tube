// What does the page hand to the car's music card (name, artist, picture)? And are the "open the app" buttons gone?
// Signed out, muted. node card.js <playwright-core> <WxH> <page address> <folder for pictures> [seconds]
// For the live page of the site the local site/live.html is served in place of the published one.
const fs = require('fs'), path = require('path');
const { chromium } = require(process.argv[2]); const [w, h] = process.argv[3].split('x').map(Number), url = process.argv[4], out = process.argv[5], secs = +(process.argv[6] || 14);
const kt = fs.readFileSync(path.join(__dirname, '../../app/src/main/java/com/nexapp/ettube/MainActivity.kt'), 'utf8');
const get = n => kt.match(new RegExp('private val ' + n + ' = """([\\s\\S]*?)"""'))[1];
(async () => {
  const b = await chromium.launch({ channel: 'msedge', headless: true, args: ['--autoplay-policy=no-user-gesture-required', '--mute-audio'] });
  const c = await b.newContext({ viewport: { width: w, height: h }, isMobile: true, hasTouch: true, locale: process.env.LANG_TEST || 'fr-FR',
    userAgent: 'Mozilla/5.0 (Linux; Android 16; SM-S936B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/' + b.version().split('.')[0] + '.0.0.0 Mobile Safari/537.36' });
  await c.addInitScript('window.__meta=[];window.ETJ={ev:function(){},meta:function(s){window.__meta.push(s)}};');
  await c.addInitScript(get('pageScript'));
  if (/et-tube\.pages\.dev\/live/.test(url)) await c.route(u => u.hostname === 'et-tube.pages.dev' && /^\/live(\.html)?$/.test(u.pathname), x => x.fulfill({ status: 200, contentType: 'text/html; charset=utf-8', body: fs.readFileSync(path.join(__dirname, '../../site/live.html'), 'utf8') }));
  const p = await c.newPage(); await p.goto(url, { waitUntil: 'load', timeout: 40000 });
  await p.addStyleTag({ content: get('wideScreenCss') });
  // A stand-in for the white "open the app" button of a signed-in account, built the way the site builds it.
  await p.evaluate(() => { const nav = document.querySelector('ytmusic-nav-bar'), box = nav && nav.querySelector('ytmusic-search-box'); if (!box) return;
    const a = document.createElement('a'); a.className = 'app-install-link app-bar-button style-scope ytmusic-nav-bar'; a.textContent = "Ouvrir l'application"; a.id = 'stand-in'; box.parentNode.insertBefore(a, box); });
  // A page opened by address starts silent in this browser; a video opened by a tap in the app has its sound. UNMUTE=1 gives it its sound.
  if (process.env.UNMUTE) { await p.waitForTimeout(3000); await p.evaluate(() => { const mp = document.getElementById('movie_player'); if (mp && mp.unMute) mp.unMute(); const v = document.querySelector('video'); if (v) v.muted = false; }); }
  await p.waitForTimeout(secs * 1000);
  const r = await p.evaluate(() => { const seen = e => { if (!e) return 'absent'; const q = e.getBoundingClientRect(); return getComputedStyle(e).display !== 'none' && q.width > 4 && q.height > 4 ? 'SEEN' : 'hidden'; };
    const v = document.querySelector('video');
    return { meta: window.__meta.map(s => { try { const o = JSON.parse(s); return o; } catch (e) { return s; } }),
      video: v ? 't=' + Math.round(v.currentTime) + ' paused=' + v.paused + ' muted=' + v.muted : 'none',
      whiteButton: seen(document.getElementById('stand-in')),
      menuRows: [].slice.call(document.querySelectorAll('ytmusic-guide-entry-renderer')).map(e => (e.innerText || '').trim().slice(0, 22) + ':' + seen(e)),
      tubeButtons: [].slice.call(document.querySelectorAll('.mobile-topbar-header-content > *')).map(e => e.tagName.toLowerCase() + '.' + String(e.className).split(' ')[0] + ':' + seen(e)) }; });
  console.log(url.slice(8, 60), w + 'x' + h);
  console.log(' card messages:', r.meta.length); r.meta.slice(0, 4).forEach(m => console.log('   ', JSON.stringify(m).slice(0, 330)));
  if (r.meta.length > 4) console.log('    last:', JSON.stringify(r.meta[r.meta.length - 1]).slice(0, 330));
  console.log(' video:', r.video, '| white button:', r.whiteButton, '| menu rows:', r.menuRows.join(', ') || 'none', '| YouTube top bar:', r.tubeButtons.join(', ') || 'none');
  // Is the picture a real picture the phone can read?
  const pic = (r.meta.filter(m => m && m.p).pop() || {}).p;
  if (pic) { const res = await c.request.get(pic).catch(() => null); console.log(' picture:', res ? res.status() + ' ' + (res.headers()['content-type'] || '') + ' ' + (await res.body()).length + ' bytes' : 'could not be fetched', pic.slice(0, 90)); }
  await p.screenshot({ path: path.join(out, 'card-' + w + '-' + url.replace(/[^a-z0-9]+/gi, '-').slice(8, 40) + '.png') });
  await b.close();
})().catch(e => { console.log('failed', String(e).slice(0, 300)); process.exit(1); });
