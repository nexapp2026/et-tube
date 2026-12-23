// A Premium offer window opens on music.youtube.com: can the page still be touched afterwards?
// The site's own "open a pop-up" action is used, exactly as its server does it. Signed out, muted.
// node offer.js <playwright-core> <none|app> <DIALOG|MODAL> <folder for pictures> [nobutton]
// nobutton: an offer without a "no thanks" button, to check the window is closed anyway.
const fs = require('fs'), path = require('path');
const { chromium } = require(process.argv[2]); const variant = process.argv[3], kind = process.argv[4], out = process.argv[5], noButton = process.argv[6] === 'nobutton';
const kt = fs.readFileSync(path.join(__dirname, '../../app/src/main/java/com/nexapp/ettube/MainActivity.kt'), 'utf8');
const get = n => kt.match(new RegExp('private val ' + n + ' = """([\\s\\S]*?)"""'))[1];
(async () => {
  const b = await chromium.launch({ channel: 'msedge', headless: true, args: ['--autoplay-policy=no-user-gesture-required', '--mute-audio'] });
  const c = await b.newContext({ viewport: { width: 412, height: 892 }, isMobile: true, hasTouch: true, locale: 'he-IL',
    userAgent: 'Mozilla/5.0 (Linux; Android 16; SM-S936B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/' + b.version().split('.')[0] + '.0.0.0 Mobile Safari/537.36' });
  await c.addInitScript('window.ETJ={ev:function(s){(window.__ev=window.__ev||[]).push(s)}};');
  if (variant === 'app') await c.addInitScript(get('pageScript'));
  const p = await c.newPage(); await p.goto('https://music.youtube.com/', { waitUntil: 'load', timeout: 40000 });
  if (variant === 'app') await p.addStyleTag({ content: get('wideScreenCss') });
  await p.waitForTimeout(6000);
  const state = () => p.evaluate(() => {
    const name = e => e ? e.tagName.toLowerCase() + (e.id ? '#' + e.id : '') : 'nothing';
    const top = document.elementFromPoint(innerWidth / 2, innerHeight / 2);
    const shown = e => { const r = e.getBoundingClientRect(), s = getComputedStyle(e); return s.display !== 'none' && s.visibility !== 'hidden' && r.width > 30 && r.height > 30; };
    return JSON.stringify({ atCentre: name(top),
      backdrop: [].slice.call(document.querySelectorAll('tp-yt-iron-overlay-backdrop')).map(e => (e.hasAttribute('opened') || e.classList.contains('opened') ? 'open' : 'closed') + ' pe=' + getComputedStyle(e).pointerEvents + ' disp=' + getComputedStyle(e).display).join(';') || 'none',
      windows: [].slice.call(document.querySelectorAll('ytmusic-popup-container tp-yt-paper-dialog')).map(e => (shown(e) ? 'seen' : 'unseen') + (e.getAttribute('aria-hidden') === 'true' ? ' closed' : ' open') + '>' + [].slice.call(e.children).map(name).join('+')).join(';') || 'none',
      offerSeen: [].slice.call(document.querySelectorAll('ytmusic-upsell-dialog-renderer')).some(shown), url: location.pathname + location.search.slice(0, 16) });
  });
  console.log(variant, kind, 'before', await state());
  await p.evaluate(([kind, noButton]) => {
    const app = document.querySelector('ytmusic-app'), t = s => ({ runs: [{ text: s }] });
    const offer = { isVisible: true, dialogMessageTitle: t('Music Premium'), dialogMessageText: t('Test offer'),
      dismissButton: { buttonRenderer: { text: t('No thanks'), style: 'STYLE_TEXT', size: 'SIZE_DEFAULT' } }, actionButton: { buttonRenderer: { text: t('Try it'), style: 'STYLE_PRIMARY', size: 'SIZE_DEFAULT' } } };
    if (noButton) { delete offer.dismissButton; offer.dismissStrategy = 'UPSELL_DIALOG_DISMISS_STRATEGY_ONLY_ACTION_BUTTON_TAP'; }
    app.dispatchEvent(new CustomEvent('yt-action', { bubbles: true, composed: true, detail: { actionName: 'yt-open-popup-action', optionalAction: false, returnValue: [],
      args: [{ openPopupAction: { popupType: kind, popup: { upsellDialogRenderer: offer } } }, app] } }));
  }, [kind, noButton]);
  await p.waitForTimeout(400); console.log(variant, kind, 'offer opened, after 0.4 s', await state());
  await p.waitForTimeout(2600); console.log(variant, kind, 'after 3 s', await state());
  await p.screenshot({ path: path.join(out, 'offer-' + variant + '-' + kind + '.png') });
  // A real finger on a song or an album, three times.
  for (let i = 1; i <= 3; i++) {
    const at = await p.evaluate(() => { const x = [].slice.call(document.querySelectorAll('ytmusic-responsive-list-item-renderer, ytmusic-two-row-item-renderer a')).filter(q => { const r = q.getBoundingClientRect(); return r.width > 20 && r.height > 20 && r.y > 80 && r.y + r.height < innerHeight - 80 && r.x >= 0 && r.x + r.width <= innerWidth; })[0]; if (!x) return null; const r = x.getBoundingClientRect(); return [r.x + r.width / 2, r.y + r.height / 2]; });
    if (!at) { console.log('nothing to tap'); break; }
    const before = await p.evaluate(() => location.href); await p.touchscreen.tap(at[0], at[1]); await p.waitForTimeout(3000);
    const after = await p.evaluate(() => location.href);
    console.log(variant, kind, 'tap', i, before === after ? 'NOTHING HAPPENED' : 'ANSWERED ' + after.slice(25, 70), await state());
    if (before !== after) break;
  }
  console.log('journal after the offer', JSON.stringify(await p.evaluate(() => (window.__ev || []).filter(s => !/tick/.test(s)))));
  // The site's own windows must still open and stay: the three-dot menu of a song.
  await p.goto('https://music.youtube.com/', { waitUntil: 'load', timeout: 40000 }); if (variant === 'app') await p.addStyleTag({ content: get('wideScreenCss') }); await p.waitForTimeout(6000);
  const dots = await p.evaluate(() => { const x = [].slice.call(document.querySelectorAll('ytmusic-responsive-list-item-renderer ytmusic-menu-renderer, ytmusic-two-row-item-renderer ytmusic-menu-renderer')).filter(q => { const r = q.getBoundingClientRect(); return r.width > 10 && r.height > 10 && r.y > 80 && r.y + r.height < innerHeight - 80 && r.x >= 0 && r.x + r.width <= innerWidth; })[0]; if (!x) return null; const r = x.getBoundingClientRect(); return [r.x + r.width / 2, r.y + r.height / 2]; });
  if (dots) { await p.touchscreen.tap(dots[0], dots[1]); await p.waitForTimeout(3000);
    const menu = await p.evaluate(() => { const m = document.querySelector('ytmusic-menu-popup-renderer'); if (!m) return 'no menu'; const r = m.getBoundingClientRect(); return (r.width > 30 && r.height > 30 && getComputedStyle(m).display !== 'none' ? 'MENU STAYS OPEN ' : 'MENU GONE ') + Math.round(r.width) + 'x' + Math.round(r.height) + ' items ' + m.querySelectorAll('ytmusic-menu-navigation-item-renderer, ytmusic-menu-service-item-renderer, ytmusic-toggle-menu-service-item-renderer').length; });
    console.log(variant, kind, 'song menu:', menu, await state()); await p.screenshot({ path: path.join(out, 'menu-' + variant + '-' + kind + '.png') });
    await p.touchscreen.tap(206, 60); await p.waitForTimeout(1500); console.log(variant, kind, 'after a tap outside the menu', await state());
  } else console.log('no three-dot menu found');
  // An ordinary window of the site (a notice with one button) must open, stay, and keep its layer.
  await p.evaluate(() => { window.__ev = []; const app = document.querySelector('ytmusic-app'), t = s => ({ runs: [{ text: s }] });
    app.dispatchEvent(new CustomEvent('yt-action', { bubbles: true, composed: true, detail: { actionName: 'yt-open-popup-action', optionalAction: false, returnValue: [],
      args: [{ openPopupAction: { popupType: 'MODAL', popup: { modalWithTitleAndButtonRenderer: { title: t('Ordinary notice'), content: t('This one must stay.'), button: { buttonRenderer: { text: t('OK'), style: 'STYLE_BLUE_TEXT', size: 'SIZE_DEFAULT' } } } } } }, app] } })); });
  await p.waitForTimeout(4000); console.log(variant, kind, 'ordinary window after 4 s', await state()); await p.screenshot({ path: path.join(out, 'notice-' + variant + '-' + kind + '.png') });
  console.log('journal', JSON.stringify(await p.evaluate(() => (window.__ev || []).filter(s => !/tick/.test(s)))));
  await b.close();
})().catch(e => { console.log('failed', String(e).slice(0, 300)); process.exit(1); });
