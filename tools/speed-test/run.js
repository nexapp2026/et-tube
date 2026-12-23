// How fast do the app's own pages open the second time (what the owner feels every day)?
// A phone-like browser on a car-like network (120 ms each way), sound off. Usage: node run.js [base]
const { chromium } = require('D:/.claude/plans/E.T-Iptv/node_modules/playwright-core');
const os = require('os'), path = require('path'), fs = require('fs');
const base = process.argv[2] || 'https://et-tube.pages.dev';
(async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'ettube-speed-'));
  const ctx = await chromium.launchPersistentContext(dir, {
    channel: 'msedge', headless: true, args: ['--mute-audio'],
    viewport: { width: 1384, height: 551 },
    userAgent: 'Mozilla/5.0 (Linux; Android 15; SM-S936B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36',
  });
  const page = await ctx.newPage();
  const cdp = await ctx.newCDPSession(page);
  await cdp.send('Network.enable');
  await cdp.send('Network.emulateNetworkConditions', { offline: false, latency: 120, downloadThroughput: 5e6 / 8, uploadThroughput: 1e6 / 8 });
  let seen = [], cached = new Set();
  cdp.on('Network.requestServedFromCache', e => cached.add(e.requestId));
  cdp.on('Network.responseReceived', e => seen.push({ id: e.requestId, url: e.response.url, status: e.response.status, cache: !!e.response.fromDiskCache }));
  for (const name of ['home.html', 'live.html']) {
    const later = [];
    for (const round of ['first', 'second', 'third', 'fourth', 'fifth', 'sixth']) {
      seen = []; cached = new Set();
      const t0 = Date.now();
      await page.goto(base + '/' + name, { waitUntil: 'load', timeout: 60000 });
      const load = Date.now() - t0;
      await page.waitForTimeout(2500);
      const own = seen.filter(r => r.url.startsWith(base));
      const fromCache = own.filter(r => r.cache || cached.has(r.id)).length, net = own.length - fromCache;
      if (round !== 'first') later.push(load);
      console.log(`${name} ${round}: ready in ${load} ms, asked the server ${net} times, from memory ${fromCache}`);
      await page.goto('about:blank');
    }
    later.sort((a, b) => a - b);
    console.log(`${name}: after the first time, usually ${later[Math.floor(later.length / 2)]} ms (fastest ${later[0]}, slowest ${later[later.length - 1]})`);
  }
  await ctx.close();
  try { fs.rmSync(dir, { recursive: true, force: true }); } catch (e) {}
})().catch(e => { console.error('FAILED', e.message); process.exit(1); });
