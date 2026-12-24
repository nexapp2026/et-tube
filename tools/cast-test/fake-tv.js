#!/usr/bin/env node
/*
 * A television that is not there. It answers on the Chromecast line the way the house's televisions were seen to
 * answer, so that the phone's own screens of "send to the screen" (the strip, the list, the bar) can be tried on
 * the cloud's phone, where there is no television. Only what the app uses is here:
 *   - it gives its name on port 8008 and takes the line on port 8009, as the real ones do;
 *   - its standard player takes a channel, plays, pauses, and its time moves on by itself;
 *   - it goes on playing when a phone lets go of its line without a word, and closes the player when the phone
 *     says goodbye or asks it to stop (that is what "I turn the phone off and it goes on" stands on);
 *   - its YouTube only gives a screen number: the real YouTube is not behind it, so no video can be sent to it.
 * A channel whose address has the word "fail" in it is refused, as a real television refuses one it cannot play.
 *
 * For the test itself, on port 8008:
 *   /fake/state        what it is doing and what it was told so far, one "name=value" a line
 *   /fake/remote-stop  as if stopped with the television's own remote
 *   /fake/off /fake/on as if switched off (its lines fall, nothing answers) and on again
 *   /fake/reset        nothing playing, the counts back to zero
 *   /fake/log          everything it heard and said
 *
 *   node fake-tv.js    (needs openssl, for the television's own certificate; stop it with Ctrl+C)
 */
const tls = require('tls'), http = require('http'), fs = require('fs'), os = require('os'), path = require('path');
const { execFileSync } = require('child_process');

const NAME = process.env.FAKE_TV_NAME || 'Test TV';
const HOST = process.env.FAKE_TV_HOST || '127.0.0.1';
const PLAYER = 'CC1AD845', YOUTUBE = '233637DE';
const NS = {
  connection: 'urn:x-cast:com.google.cast.tp.connection',
  heartbeat: 'urn:x-cast:com.google.cast.tp.heartbeat',
  receiver: 'urn:x-cast:com.google.cast.receiver',
  media: 'urn:x-cast:com.google.cast.media',
  youtube: 'urn:x-cast:com.google.youtube.mdx',
};

const lines = [];
const started = Date.now();
function log(s) {
  const line = ((Date.now() - started) / 1000).toFixed(1).padStart(7) + '  ' + s;
  lines.push(line);
  console.log(line);
}

/* ---------- what the television is doing ---------- */

let on = true;
let volume = { level: 0.2, muted: false };
let app = null;      // { appId, sessionId, transportId, name }
let media = null;    // { id, contentId, contentType, streamType, title, state, at, since }
let told = {};       // how many times each thing was asked of it
let serial = 0;
const phones = new Set();

const count = (what) => { told[what] = (told[what] || 0) + 1; };
const now = () => (media ? media.at + (media.state === 'PLAYING' ? (Date.now() - media.since) / 1000 : 0) : 0);

function receiverStatus(requestId) {
  const status = { volume: { controlType: 'attenuation', level: volume.level, muted: volume.muted, stepInterval: 0.05 } };
  if (app) {
    status.applications = [{
      appId: app.appId, displayName: app.name, isIdleScreen: false, launchedFromCloud: false,
      namespaces: [{ name: NS.media }, { name: NS.youtube }], sessionId: app.sessionId, statusText: app.name,
      transportId: app.transportId, universalAppId: app.appId,
    }];
  }
  return { type: 'RECEIVER_STATUS', requestId: requestId || 0, status };
}

function mediaStatus(requestId) {
  const status = [];
  if (media) {
    status.push({
      mediaSessionId: media.id, playbackRate: 1, playerState: media.state, currentTime: +now().toFixed(3),
      supportedMediaCommands: 12303, volume: { level: 1, muted: false }, currentItemId: 1,
      media: { contentId: media.contentId, contentType: media.contentType, streamType: media.streamType,
               metadata: { metadataType: 0, title: media.title } },
    });
  }
  return { type: 'MEDIA_STATUS', requestId: requestId || 0, status };
}

function closeApp(why) {
  if (!app) return;
  log('the app ' + app.appId + ' closes: ' + why);
  app = null;
  media = null;
}

/* ---------- the line ---------- */

function varint(n) {
  const out = [];
  while (n >= 0x80) { out.push((n % 0x80) | 0x80); n = Math.floor(n / 0x80); }
  out.push(n);
  return Buffer.from(out);
}
function words(tag, text) {
  const b = Buffer.from(text, 'utf8');
  return Buffer.concat([Buffer.from([tag]), varint(b.length), b]);
}
/* The envelope of a message: 1 version, 2 from, 3 to, 4 subject, 5 kind of content (0 = text), 6 the text. */
function pack(from, to, ns, text) {
  const body = Buffer.concat([Buffer.from([0x08, 0]), words(0x12, from), words(0x1a, to), words(0x22, ns), Buffer.from([0x28, 0]), words(0x32, text)]);
  const head = Buffer.alloc(4);
  head.writeUInt32BE(body.length);
  return Buffer.concat([head, body]);
}
function unpack(b) {
  const got = { from: '', to: '', ns: '', text: null };
  let p = 0;
  const number = () => {
    let v = 0, mul = 1;
    while (p < b.length) { const c = b[p++]; v += (c & 0x7f) * mul; mul *= 0x80; if (c < 0x80) break; }
    return v;
  };
  while (p < b.length) {
    const tag = number(), field = Math.floor(tag / 8), kind = tag % 8;
    if (kind === 0) number();
    else if (kind === 2) {
      const n = number();
      if (p + n > b.length) break;
      const s = b.toString('utf8', p, p + n);
      if (field === 2) got.from = s; else if (field === 3) got.to = s; else if (field === 4) got.ns = s; else if (field === 6) got.text = s;
      p += n;
    } else if (kind === 1) p += 8;
    else if (kind === 5) p += 4;
    else break;
  }
  return got;
}

function say(phone, from, to, ns, data) {
  if (phone.socket.destroyed) return;
  try { phone.socket.write(pack(from, to, ns, JSON.stringify(data))); } catch (e) {}
}
/* Every phone on the line hears what the television is doing; only those that joined the app hear about the video. */
function tellAll(except) {
  for (const p of phones) if (p !== except) say(p, 'receiver-0', '*', NS.receiver, receiverStatus(0));
}
function tellMedia(except) {
  if (!app) return;
  for (const p of phones) if (p !== except && p.joined.has(app.transportId)) say(p, app.transportId, '*', NS.media, mediaStatus(0));
}

function hear(phone, m) {
  let d;
  try { d = JSON.parse(m.text); } catch (e) { return; }
  const type = String(d.type || '');
  if (m.ns === NS.heartbeat) {
    if (type === 'PING') say(phone, m.to, m.from, NS.heartbeat, { type: 'PONG' });
    return;
  }
  count(type);
  log('phone ' + phone.n + ' -> ' + type + (d.appId ? ' ' + d.appId : '') + (m.ns === NS.connection ? ' (' + m.to + ')' : ''));
  if (m.ns === NS.connection) {
    if (type === 'CONNECT') phone.joined.add(m.to);
    else if (type === 'CLOSE') {
      phone.joined.delete(m.to);
      // The standard player closes itself when the last phone says goodbye. YouTube stays.
      const others = app && [...phones].some((p) => p !== phone && p.joined.has(app.transportId));
      if (app && m.to === app.transportId && app.appId === PLAYER && !others) {
        closeApp('the phone said goodbye');
        tellAll(null);
      }
    }
    return;
  }
  if (m.ns === NS.receiver) {
    if (type === 'LAUNCH') {
      if (d.appId !== PLAYER && d.appId !== YOUTUBE) {
        say(phone, 'receiver-0', m.from, NS.receiver, { type: 'LAUNCH_ERROR', reason: 'NOT_FOUND', requestId: d.requestId || 0 });
        return;
      }
      closeApp('another one is opened');
      const id = ++serial;
      app = { appId: d.appId, sessionId: 'session-' + id, transportId: 'transport-' + id, name: d.appId === PLAYER ? 'Default Media Receiver' : 'YouTube' };
    } else if (type === 'STOP') {
      if (app && (!d.sessionId || d.sessionId === app.sessionId)) closeApp('the phone asked');
    } else if (type === 'SET_VOLUME') {
      const v = d.volume || {};
      if (typeof v.level === 'number') volume.level = Math.max(0, Math.min(1, Math.round(v.level * 100) / 100));
      if (typeof v.muted === 'boolean') volume.muted = v.muted;
    } else if (type !== 'GET_STATUS') return;
    say(phone, 'receiver-0', m.from, NS.receiver, receiverStatus(d.requestId));
    if (type !== 'GET_STATUS') tellAll(phone);
    return;
  }
  if (!app || m.to !== app.transportId) return;
  if (m.ns === NS.youtube) {
    if (type === 'getMdxSessionStatus' && app.appId === YOUTUBE) {
      say(phone, app.transportId, m.from, NS.youtube, { type: 'mdxSessionStatus', data: { screenId: 'fakescreen0000000000000000', deviceId: 'fake' } });
    }
    return;
  }
  if (m.ns !== NS.media) return;
  if (type === 'LOAD') {
    const wanted = d.media || {};
    if (app.appId !== PLAYER || !wanted.contentId || /fail/.test(wanted.contentId)) {
      // What played before is gone by then: the player stays open with nothing on it.
      media = null;
      say(phone, app.transportId, m.from, NS.media, { type: 'LOAD_FAILED', requestId: d.requestId || 0 });
      tellMedia(null);
      return;
    }
    media = {
      id: ++serial, contentId: wanted.contentId, contentType: wanted.contentType || '', streamType: wanted.streamType || 'BUFFERED',
      title: (wanted.metadata && wanted.metadata.title) || '', state: 'BUFFERING', at: 0, since: Date.now(),
    };
    const mine = media;
    // A real television needs a moment before the picture is there.
    setTimeout(() => {
      if (media !== mine || mine.state !== 'BUFFERING') return;
      mine.state = 'PLAYING';
      mine.since = Date.now();
      tellMedia(null);
    }, 700);
  } else if (type === 'PAUSE' || type === 'PLAY' || type === 'SEEK') {
    if (!media || d.mediaSessionId !== media.id) {
      say(phone, app.transportId, m.from, NS.media, { type: 'INVALID_REQUEST', reason: 'INVALID_MEDIA_SESSION_ID', requestId: d.requestId || 0 });
      return;
    }
    media.at = type === 'SEEK' && typeof d.currentTime === 'number' ? d.currentTime : now();
    media.since = Date.now();
    if (type === 'PAUSE') media.state = 'PAUSED';
    if (type === 'PLAY') media.state = 'PLAYING';
  } else if (type !== 'GET_STATUS') return;
  say(phone, app.transportId, m.from, NS.media, mediaStatus(d.requestId));
  if (type !== 'GET_STATUS') tellMedia(phone);
}

/* ---------- the two doors ---------- */

function certificate() {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'fake-tv-'));
  const key = path.join(dir, 'key.pem'), cert = path.join(dir, 'cert.pem');
  // A television signs its line by itself; so does this one.
  execFileSync('openssl', ['req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-keyout', key, '-out', cert, '-days', '3', '-subj', '/CN=fake-tv'], { stdio: 'ignore' });
  const got = { key: fs.readFileSync(key), cert: fs.readFileSync(cert) };
  try { fs.rmSync(dir, { recursive: true }); } catch (e) {}
  return got;
}

let phoneCount = 0;
const line = tls.createServer(certificate(), (socket) => {
  const phone = { socket, n: ++phoneCount, joined: new Set() };
  phones.add(phone);
  log('phone ' + phone.n + ' is on the line');
  let waiting = Buffer.alloc(0);
  socket.on('data', (chunk) => {
    waiting = Buffer.concat([waiting, chunk]);
    while (waiting.length >= 4) {
      const size = waiting.readUInt32BE(0);
      if (size > 512 * 1024) { socket.destroy(); return; }
      if (waiting.length < 4 + size) break;
      const m = unpack(waiting.subarray(4, 4 + size));
      waiting = waiting.subarray(4 + size);
      if (m.text !== null) hear(phone, m);
    }
  });
  const gone = () => {
    if (!phones.delete(phone)) return;
    // A line that falls says nothing to the app on the screen: it plays on.
    log('phone ' + phone.n + ' is off the line' + (app ? ', the television goes on with ' + app.appId : ''));
  };
  socket.on('close', gone);
  socket.on('error', gone);
});
line.on('tlsClientError', () => {});

function listen() {
  line.listen(8009, HOST, () => log('"' + NAME + '" takes the line on ' + HOST + ':8009'));
}

function state() {
  const t = Object.keys(told).sort().map((k) => k + ':' + told[k]).join(' ');
  return [
    'on=' + on, 'name=' + NAME, 'app=' + (app ? app.appId : ''), 'state=' + (media ? media.state : ''),
    'at=' + now().toFixed(1), 'content=' + (media ? media.contentId : ''), 'title=' + (media ? media.title : ''),
    'level=' + volume.level.toFixed(2), 'muted=' + volume.muted, 'phones=' + phones.size, 'told=' + t,
    'stops=' + (told.STOP || 0), 'goodbyes=' + (told.CLOSE || 0), 'loads=' + (told.LOAD || 0), '',
  ].join('\n');
}

const door = http.createServer((req, res) => {
  const url = req.url.split('?')[0];
  const text = (code, body) => { res.writeHead(code, { 'Content-Type': 'text/plain; charset=utf-8' }); res.end(body); };
  if (url === '/setup/eureka_info') {
    // A television that is switched off answers nothing at all.
    if (!on) { req.socket.destroy(); return; }
    res.writeHead(200, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify({ name: NAME }));
  } else if (url === '/fake/state') text(200, state());
  else if (url === '/fake/log') text(200, lines.join('\n') + '\n');
  else if (url === '/fake/remote-stop') {
    log('TEST: stopped with the television\'s own remote');
    closeApp('its own remote');
    tellAll(null);
    text(200, state());
  } else if (url === '/fake/off') {
    log('TEST: switched off');
    if (on) {
      on = false;
      app = null;
      media = null;
      line.close();
      for (const p of phones) p.socket.destroy();
    }
    text(200, state());
  } else if (url === '/fake/on') {
    log('TEST: switched on');
    if (!on) { on = true; listen(); }
    text(200, state());
  } else if (url === '/fake/reset') {
    log('TEST: reset');
    app = null;
    media = null;
    told = {};
    volume = { level: 0.2, muted: false };
    tellAll(null);
    text(200, state());
  } else text(404, 'not here\n');
});

listen();
door.listen(8008, HOST, () => log('"' + NAME + '" gives its name on ' + HOST + ':8008'));
