// "Send to the screen", the part that lives in the pages: what the page answers when the app asks "what is on now?",
// that it goes silent when a television takes over, that what is opened next is handed to the app, that the phone
// carries on when the owner stops, and that it stays silent when it ends in any other way. The page script comes straight out of MainActivity.kt, and the channels
// page is the one in this folder (site/live.html), not the published one. No television is needed.
//   node tools/cast-test/page.js [live|tube|stand|music ...]
const fs = require('fs'), path = require('path');
const { chromium } = require(process.env.PLAYWRIGHT_CORE || 'D:/.claude/plans/E.T-Iptv/node_modules/playwright-core');
const root = path.join(__dirname, '../..');
const kt = fs.readFileSync(path.join(root, 'app/src/main/java/com/nexapp/ettube/MainActivity.kt'), 'utf8');
const script = kt.match(/private val pageScript = """([\s\S]*?)"""/)[1];
const liveHtml = fs.readFileSync(path.join(root, 'site/live.html'), 'utf8');
// In the app every frame of a page (a sign-in, an advert, a player inside the page) runs the script and talks into the
// same ear. So here too: what any frame says about the strip lands in one list (__etCan, kept on this side).
const FAKE = 'window.__casts=[];window.ETJ={ev:function(){},meta:function(){},last:function(){return ""},cast:function(j){window.__casts.push(JSON.parse(j))},castCan:function(c){try{window.__etCan(!!c)}catch(e){}}};';
const said = new Map();   // page -> everything its frames said about the strip, in order

let bad = 0;
const lines = [];
const check = (who, what, ok, more) => { if (!ok) bad++; lines.push(who + ': ' + (ok ? 'PASS ' : 'FAIL ') + what + (more !== undefined ? '  (' + more + ')' : '')); };
const until = async (p, fn, arg, ms) => { try { await p.waitForFunction(fn, arg, { timeout: ms || 15000 }); return true; } catch (e) { return false; } };
const video = p => p.evaluate(() => { const v = document.querySelector('video.html5-main-video') || document.querySelector('video'); return v ? { paused: v.paused, at: +v.currentTime.toFixed(1) } : null; });
const lastCast = p => p.evaluate(() => window.__casts[window.__casts.length - 1] || null);
// What the page told the app last about the strip "send to the screen": true = there is something to send.
const strip = async (p, want) => {
  const last = () => { const a = said.get(p) || []; return a.length ? a[a.length - 1].can : null; };
  for (let i = 0; i < 40 && last() !== want; i++) await p.waitForTimeout(100);
  return last();
};
// A frame is put inside the page, as the sites do by themselves (a sign-in, an advert). The app's script runs in it
// too; it must not change what the app was told about the strip. True once the script really ran in such a frame.
const addFrame = async p => {
  for (const src of ['about:blank', 'https://et-tube.pages.dev/test.html']) {
    await p.evaluate(u => { const f = document.createElement('iframe'); f.src = u; f.style.cssText = 'width:10px;height:10px;position:fixed;left:0;top:0'; document.body.appendChild(f); }, src);
    await p.waitForTimeout(2500);
    for (const f of p.frames()) {
      if (f === p.mainFrame()) continue;
      let ran = false;
      try { ran = await f.evaluate(() => !!window.__ettube && !!window.ETJ); } catch (e) {}
      if (ran) return true;
    }
  }
  return false;
};

const TESTS = {
  async live(c) {
    const p = await c.newPage();
    await p.goto('https://et-tube.pages.dev/live.html?play=Euronews', { waitUntil: 'domcontentloaded', timeout: 40000 });
    check('channels', 'the channel plays on the phone first', await until(p, () => { const v = document.querySelector('video'); return v && v.currentTime > 0.5; }, null, 30000));
    let now = await p.evaluate(() => window.__etNow());
    check('channels', 'what is on now = the channel and its address', !!now && now.kind === 'hls' && now.ok === true && now.name === 'Euronews' && /^https:\/\/.+m3u8/.test(now.src), JSON.stringify(now).slice(0, 110));
    check('channels', 'the page tells the app there is something to send (the strip appears)', (await strip(p, true)) === true);
    check('channels', 'a frame inside the page runs the script too (as in the app)', await addFrame(p));
    check('channels', 'and it does not take the strip away', (await strip(p, true)) === true, JSON.stringify(said.get(p)));
    await p.evaluate(() => window.__etCastOn(true, 'hls:Euronews', -1));
    await p.waitForTimeout(800);
    check('channels', 'a television took over: no player left on the phone', (await video(p)) === null);
    check('channels', 'the page says it plays on the screen', (await p.evaluate(() => document.getElementById('msg').textContent)) === 'מתנגן על המסך');
    const before = await p.evaluate(() => window.__casts.length);
    await p.evaluate(() => window.__etMedia('next'));
    await p.waitForTimeout(600);
    let sent = await lastCast(p);
    check('channels', '"next" hands the next channel to the app', (await p.evaluate(() => window.__casts.length)) === before + 1 && sent && sent.ok && sent.name !== 'Euronews', sent && sent.name);
    check('channels', 'and nothing plays on the phone', (await video(p)) === null);
    for (const [name, want] of [['M6', /playlist\.m3u8\?bitrate=3192000&audioId=1&videoId=8$/], ['Crime District', /\?bitrate=3192000&audioId=1&videoId=8$/], ['TF1', /playlist\.m3u8$/], ['Canal+', /^http:\/\/.+index\.m3u8$/]]) {
      await p.evaluate(n => play(ZAP.filter(x => x.name === n)[0]), name);
      sent = await lastCast(p);
      check('channels', name + ' goes out with the address the television can play', !!sent && sent.ok && sent.name === name && want.test(sent.src), sent && sent.src.slice(-60));
    }
    for (const name of ['TV5Monde', 'CNEWS', 'franceinfo']) {
      await p.evaluate(n => play(ZAP.filter(x => x.name === n)[0]), name);
      sent = await lastCast(p);
      const said = await p.evaluate(() => document.getElementById('msg').textContent);
      check('channels', name + ' is marked as one that cannot be sent', !!sent && sent.ok === false && sent.name === name && said === 'את הערוץ הזה אי אפשר לשלוח למסך' && (await video(p)) === null, said);
    }
    check('channels', 'on a channel that cannot be sent the strip is not offered', (await strip(p, false)) === false);
    // It ends without the owner having stopped it (the television was switched off, someone else took it, the phone
    // was away and the television is no longer on it): the phone must never start playing by itself.
    await p.evaluate(() => play(ZAP.filter(x => x.name === 'Euronews')[0]));
    await p.evaluate(() => window.__etCastOn(false, '', -1));
    await p.waitForTimeout(2500);
    check('channels', 'the television went away by itself: nothing starts playing on the phone', (await video(p)) === null);
    check('channels', 'and the page is back on the list of channels', await p.evaluate(() => !document.body.classList.contains('playing')));
    check('channels', 'on the list of channels there is nothing to send (no strip)', (await strip(p, false)) === false);
    // The owner's own stop: the channel carries on here.
    await p.evaluate(() => window.__etCastOn(true, '', -1));
    await p.evaluate(() => { history.pushState({ playing: 1 }, ''); play(ZAP.filter(x => x.name === 'Euronews')[0]); });
    check('channels', 'sent again: silent on the phone', (await video(p)) === null && (await p.evaluate(() => document.getElementById('msg').textContent)) === 'מתנגן על המסך');
    await p.evaluate(() => window.__etCastOn(false, '', 0));
    check('channels', 'stopped by the owner: the channel plays on the phone again', await until(p, () => { const v = document.querySelector('video'); return v && !v.paused && v.currentTime > 0.5; }, null, 30000));
    // An app from before this feature never calls any of it: the page must behave as it always did.
    const q = await c.newPage();
    await q.addInitScript('window.ETJ={ev:function(){},meta:function(){},last:function(){return ""}};');
    await q.goto('https://et-tube.pages.dev/live.html?play=Euronews', { waitUntil: 'domcontentloaded', timeout: 40000 });
    check('channels', 'an older app (no "send to the screen") still plays as before', await until(q, () => { const v = document.querySelector('video'); return v && v.currentTime > 0.5; }, null, 30000));
    await q.evaluate(() => window.__etMedia('next'));
    check('channels', 'and "next" still changes the channel there', await until(q, () => document.getElementById('title').textContent !== 'Euronews' && !!document.querySelector('video'), null, 10000));
  },
  async tube(c) {
    const p = await c.newPage();
    await p.goto('https://m.youtube.com/watch?v=kJQP7kiw5Fk', { waitUntil: 'domcontentloaded', timeout: 40000 });
    const plays = await until(p, () => { const v = document.querySelector('video.html5-main-video'); return v && v.currentTime > 2 && !v.paused; }, null, 30000);
    // Opened directly, the site starts without sound until a tap: the phone would have sound. Same thing for this test.
    await p.evaluate(() => { const m = document.getElementById('movie_player'); if (m && m.unMute) m.unMute(); const v = document.querySelector('video.html5-main-video'); if (v) v.muted = false; });
    check('YouTube', 'the video plays on the phone first', plays);
    let now = await p.evaluate(() => window.__etNow());
    check('YouTube', 'what is on now = the video and the second it has reached', !!now && now.kind === 'yt' && now.ok && now.id === 'kJQP7kiw5Fk' && now.t >= 2, JSON.stringify(now));
    check('YouTube', 'the page tells the app there is something to send (the strip appears)', (await strip(p, true)) === true);
    check('YouTube', 'a frame inside the page runs the script too (as in the app)', await addFrame(p));
    check('YouTube', 'and it does not take the strip away', (await strip(p, true)) === true, JSON.stringify(said.get(p)));
    await p.evaluate(() => window.__etCastOn(true, 'yt:kJQP7kiw5Fk', -1));
    await p.waitForTimeout(3000);
    let v = await video(p);
    check('YouTube', 'a television took over: the phone is paused and stays so', !!v && v.paused, JSON.stringify(v));
    check('YouTube', 'the same video is not sent a second time', (await p.evaluate(() => window.__casts.length)) === 0);
    // Another video is opened from the list under the player.
    const opened = await p.evaluate(() => {
      const a = [].slice.call(document.querySelectorAll('a[href*="/watch?v="]')).filter(x => x.href.indexOf('kJQP7kiw5Fk') < 0 && x.offsetParent)[0];
      if (!a) return null; a.click(); return (a.href.match(/[?&]v=([^&]+)/) || [])[1];
    });
    const got = await until(p, () => window.__casts.length > 0, null, 15000);
    let sent = await lastCast(p);
    check('YouTube', 'another video opened on the phone is handed to the app, from its start', got && !!sent && sent.kind === 'yt' && sent.id === opened && sent.t === 0, JSON.stringify(sent));
    await p.waitForTimeout(5000);
    v = await video(p);
    check('YouTube', 'and the phone stays silent on it', !!v && v.paused, JSON.stringify(v));
    check('YouTube', 'it is handed over once only', (await p.evaluate(() => window.__casts.length)) === 1);
    // It ends without the owner having stopped it: the phone stays as it is, paused.
    await p.evaluate(() => window.__etCastOn(false, '', -1));
    await p.waitForTimeout(3000);
    v = await video(p);
    check('YouTube', 'the television went away by itself: the phone does not start playing', !!v && v.paused, JSON.stringify(v));
    await p.evaluate(() => window.__etCastOn(true, '', -1));
    await p.evaluate(() => window.__etCastOn(false, '', 42));
    const back = await until(p, () => { const x = document.querySelector('video.html5-main-video'); return x && !x.paused && x.currentTime >= 42 && x.currentTime < 60; }, null, 20000);
    check('YouTube', 'stopped by the owner: the phone carries on from the second the television had reached (42)', back, JSON.stringify(await video(p)));
    // Opened straight from an address the site plays without sound until a tap. That video goes to the television
    // like any other, so it must stop on the phone too (and not go on silently beside the television).
    await p.evaluate(() => { const m = document.getElementById('movie_player'); if (m && m.mute) m.mute(); const x = document.querySelector('video.html5-main-video'); if (x) { x.muted = true; x.play(); } });
    const silent = await until(p, () => { const x = document.querySelector('video.html5-main-video'); return x && x.muted && !x.paused; }, null, 8000);
    await p.evaluate(() => window.__etCastOn(true, 'yt:' + window.__etNow().id, -1));
    await p.waitForTimeout(2500);
    v = await video(p);
    check('YouTube', 'a video without sound is stopped on the phone too when a television takes over', silent && !!v && v.paused, 'was playing silent: ' + silent + ' now ' + JSON.stringify(v));
    await p.evaluate(() => window.__etCastOn(false, '', -1));
    // YouTube's own front page: no video is open, so there is nothing to send.
    await p.goto('https://m.youtube.com/', { waitUntil: 'domcontentloaded', timeout: 40000 });
    check('YouTube', 'on the front page there is nothing to send (no strip)', (await strip(p, false)) === false, JSON.stringify(said.get(p)));
  },
  // The page that stands in for a channel in the cloud's test (site/test-cast.html): it must answer the app the way
  // the channels page does, or that test proves nothing.
  async stand(c) {
    const p = await c.newPage();
    await p.goto('https://et-tube.pages.dev/test-cast.html', { waitUntil: 'domcontentloaded', timeout: 40000 });
    const text = () => p.evaluate(() => document.getElementById('said').textContent);
    check('stand-in', 'its small video plays on the phone first', await until(p, () => { const v = document.querySelector('video'); return v && v.currentTime > 0.3 && !v.paused; }, null, 30000));
    let now = await p.evaluate(() => window.__etNow());
    check('stand-in', 'what is on now = a channel and its address', !!now && now.kind === 'hls' && now.ok === true && now.name === 'Test 1' && /test-cast-1\.m3u8$/.test(now.src), JSON.stringify(now));
    check('stand-in', 'the page tells the app there is something to send (the strip appears)', (await strip(p, true)) === true);
    await p.evaluate(() => window.__etCastOn(true, 'hls:Test 1', -1));
    await p.waitForTimeout(600);
    check('stand-in', 'a television took over: the phone is paused', ((await video(p)) || {}).paused === true && (await text()) === 'on the television', await text());
    await p.click('#next');
    let sent = await lastCast(p);
    check('stand-in', '"next channel" hands the next one to the app', !!sent && sent.ok && sent.name === 'Test 2' && /test-cast-2\.m3u8$/.test(sent.src), JSON.stringify(sent));
    await p.click('#bad');
    sent = await lastCast(p);
    check('stand-in', '"bad channel" hands over one the television will refuse', !!sent && sent.ok && sent.name === 'Test 3' && /fail/.test(sent.src), JSON.stringify(sent));
    await p.evaluate(() => window.__etCastOn(false, '', -1));
    await p.waitForTimeout(600);
    check('stand-in', 'over by itself: the phone stays silent', ((await video(p)) || {}).paused === true && /stays silent/.test(await text()), await text());
    await p.evaluate(() => window.__etCastOn(true, '', -1));
    await p.evaluate(() => window.__etCastOn(false, '', 0));
    check('stand-in', 'stopped by the owner: the phone carries on', await until(p, () => { const v = document.querySelector('video'); return v && !v.paused; }, null, 8000) && (await text()) === 'back on the phone', await text());
    await p.click('#none');
    check('stand-in', '"nothing to send": the strip is taken away', (await strip(p, false)) === false);
    await p.click('#some');
    check('stand-in', '"something to send": the strip is back', (await strip(p, true)) === true);
  },
  async music(c) {
    const p = await c.newPage();
    await p.goto('https://music.youtube.com/watch?v=kJQP7kiw5Fk&list=RDAMVMkJQP7kiw5Fk', { waitUntil: 'domcontentloaded', timeout: 40000 });
    await until(p, () => !!document.getElementById('movie_player'), null, 30000);
    const now = await p.evaluate(() => window.__etNow());
    check('YouTube Music', 'the page tells the app there is something to send (the strip appears)', (await strip(p, true)) === true);
    check('YouTube Music', 'what is on now = the song and its list', !!now && now.kind === 'yt' && now.id === 'kJQP7kiw5Fk' && now.list === 'RDAMVMkJQP7kiw5Fk', JSON.stringify(now));
  }
};

(async () => {
  const b = await chromium.launch({ channel: 'msedge', headless: true, args: ['--autoplay-policy=no-user-gesture-required', '--mute-audio'] });
  for (const k of (process.argv.length > 2 ? process.argv.slice(2) : Object.keys(TESTS))) {
    const c = await b.newContext({ viewport: { width: 411, height: 780 }, isMobile: true, hasTouch: true, locale: 'fr-FR',
      userAgent: 'Mozilla/5.0 (Linux; Android 16; SM-S936B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/' + b.version().split('.')[0] + '.0.0.0 Mobile Safari/537.36' });
    await c.route(/et-tube\.pages\.dev\/live(\.html)?(\?.*)?$/, r => r.fulfill({ status: 200, contentType: 'text/html; charset=utf-8', body: liveHtml }));
    await c.route(/et-tube\.pages\.dev\/test-cast(\.html)?(\?.*)?$/, r => r.fulfill({ status: 200, contentType: 'text/html; charset=utf-8', body: fs.readFileSync(path.join(root, 'site/test-cast.html'), 'utf8') }));
    await c.exposeBinding('__etCan', (source, can) => { const a = said.get(source.page) || []; a.push({ can: !!can, main: source.frame === source.page.mainFrame() }); said.set(source.page, a); });
    await c.addInitScript(FAKE);
    await c.addInitScript(script);
    try { await TESTS[k](c); } catch (e) { check(k, 'ran to its end', false, String(e).split('\n')[0].slice(0, 160)); }
    await c.close();
  }
  await b.close();
  console.log(lines.join('\n'));
  console.log(bad ? bad + ' FAILED' : 'ALL GOOD');
  process.exit(bad ? 1 : 0);
})();
