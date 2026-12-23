// A normally started Edge (no automation flags), muted, phone-sized, driven through its debugging port.
// node real.js <playwright-core> <none|app|file.js> <page address> <seconds> <port> [next]
const fs = require('fs'), path = require('path'), os = require('os'), cp = require('child_process');
const { chromium } = require(process.argv[2]); const [, , , variant, url, secs, port, extra] = process.argv;
const kt = fs.readFileSync(path.join(__dirname, '../../app/src/main/java/com/nexapp/ettube/MainActivity.kt'), 'utf8');
const get = n => kt.match(new RegExp('private val ' + n + ' = """([\\s\\S]*?)"""'))[1];
const code = variant === 'none' ? '' : variant === 'app' ? get('pageScript') : fs.readFileSync(variant, 'utf8');
const ads = /(^|\.)(doubleclick\.net|googlesyndication\.com|googleadservices\.com|adservice\.google\.com)$/;
const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'ettube-real-'));
const exe = ['C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', 'C:/Program Files/Microsoft/Edge/Application/msedge.exe'].find(fs.existsSync);
const ua = 'Mozilla/5.0 (Linux; Android 16; SM-S936B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/' + (process.env.CHROME || '143') + '.0.0.0 Mobile Safari/537.36';
const child = cp.spawn(exe, ['--remote-debugging-port=' + port, '--user-data-dir=' + dir, '--mute-audio', '--no-first-run', '--no-default-browser-check',
  '--window-position=-3000,-3000', '--window-size=412,800', '--autoplay-policy=no-user-gesture-required', '--disable-backgrounding-occluded-windows', '--lang=fr-FR', '--user-agent=' + ua, 'about:blank'], { stdio: 'ignore' });
const done = code => { try { cp.execSync('taskkill /PID ' + child.pid + ' /T /F', { stdio: 'ignore' }); } catch (e) {} setTimeout(() => { try { fs.rmSync(dir, { recursive: true, force: true }); } catch (e) {} process.exit(code); }, 1500); };
(async () => {
  let b; for (let i = 0; i < 40 && !b; i++) { await new Promise(r => setTimeout(r, 500)); b = await chromium.connectOverCDP('http://127.0.0.1:' + port).catch(() => null); }
  const c = b.contexts()[0];
  await c.addInitScript('window.ETJ={ev:function(s){(window.__ev=window.__ev||[]).push(Math.round(performance.now()/1000)+" "+s)}};');
  if (code && !process.env.NOROUTE) { await c.route(u => ads.test(u.hostname), x => x.fulfill({ status: 200, contentType: 'text/plain', body: '' })); await c.addInitScript(code); }
  const p = await c.newPage(); const net = {};
  p.on('response', r => { const u = r.url(); const k = /googlevideo\.com\/videoplayback/.test(u) ? 'media' : /youtubei\/v1\/(\w+)/.test(u) ? RegExp.$1 : null; if (k) net[k + ' ' + r.status()] = (net[k + ' ' + r.status()] || 0) + 1; });
  await p.goto(url, { waitUntil: 'load', timeout: 40000 });
  if (code) await p.addStyleTag({ content: get('wideScreenCss') }).catch(() => {});
  const log = []; let last = '';
  for (let t = 5; t <= +secs; t += 5) {
    await p.waitForTimeout(5000);
    if (extra === 'next' && t % 30 === 0) await p.evaluate(() => { try { document.getElementById('movie_player').nextVideo(); } catch (e) {} });
    const s = await p.evaluate(() => { const v = document.querySelector('video'), m = document.getElementById('movie_player'); if (!v) return 'no video';
      let id = ''; try { id = m.getVideoData().video_id; } catch (e) {}
      return id + ' ' + (document.querySelector('.ad-showing,.ad-interrupting') ? 'AD ' : '') + Math.round(v.currentTime) + '/' + (v.buffered.length ? Math.round(v.buffered.end(v.buffered.length - 1)) : 0) + (v.paused ? 'P' : '') + ' st' + (m && m.getPlayerState ? m.getPlayerState() : '?'); }).catch(e => 'err');
    const id = s.split(' ')[0]; log.push(id === last ? s.slice(id.length + 1) : s); last = id;
  }
  const more = await p.evaluate(() => ({ webdriver: navigator.webdriver, ev: (window.__ev || []).filter(x => !/tick|visibility/.test(x)).slice(-14), err: (document.querySelector('.ytp-error, ytmusic-player-error-message-renderer') || {}).innerText || '' })).catch(() => ({}));
  console.log(variant, url.slice(8, 60), '\n  ', log.join(' | '), '\n  ', JSON.stringify(net), JSON.stringify(more));
  done(0);
})().catch(e => { console.log('failed', variant, String(e).slice(0, 200)); done(1); });
