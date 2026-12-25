package com.nexapp.ettube

import android.accounts.AccountManager
import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityOptions
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.media.session.MediaSession
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * One screen, two parts: YouTube's own mobile site, and the live channels page. A small switch at the
 * top of the screen goes from one to the other.
 *
 * The app exists to be shown on the car screen by Android Auto while the car is parked. Android Auto
 * closes parked apps by itself when the car moves.
 */
class MainActivity : Activity() {

    companion object {
        /** The owner touched the black phone screen away: do not put it back during this session. */
        @Volatile
        var dimDismissed = false
    }

    /* The screens of the menu: the app's own home page, YouTube, the live channels, films, music. */
    private val home = "https://et-tube.pages.dev/home.html"
    private val tube = "https://m.youtube.com/"
    private val music = "https://music.youtube.com/"
    /** The owner's own YouTube: playlists, history, saved videos (shown once signed in). */
    private val library = "https://m.youtube.com/feed/library"
    private val live = "https://et-tube.pages.dev/live.html"
    private val films = "https://et-tube.pages.dev/films.html"

    /** Advertising servers: nothing is ever loaded from them. */
    private val adHosts = listOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com",
        "hiibel.com", "doorstepfiddlestickswing.com", "popads.net", "popcash.net",
        "propellerads.com", "pushnotificationtool.com", "disqusads.com"
    )

    /*
     * A car screen is far wider than a video. Left alone, the site draws the player taller than the
     * screen (the bottom of the picture and the controls fall off it), and its full-screen mode leaves
     * black bands on both sides.
     *   - On the page: the player is never taller than the screen, the whole picture stays visible.
     *   - In full screen: the picture fills the whole screen and nothing is cut, so it is stretched a
     *     little. A picture of a very different shape (an upright video) keeps its own shape instead
     *     (class ettube-natural). These rules must stay stronger than the page rules above: when they
     *     were weaker (1.0.31) the full-screen picture shrank to the page's player height.
     * Only on a video's own page (class ettube-watch, set by the page script): elsewhere the site keeps
     * an empty player, and a height on it was a black box over the library that blocked all touches.
     * 48px is the height of the site's top bar. Checked on the live site at 1200x480.
     *
     * The page rules must never reach full screen (class ettube-full, set by the page script while
     * anything is in full screen). They did: the player's inner boxes stayed 48px short and cut the
     * bottom of the picture, seen on a phone turned on its side in full screen (23.12.2026). In full
     * screen the inner boxes are as high as the screen.
     */
    private val wideScreenCss = """
        @media (min-aspect-ratio: 3/2) {
          html.ettube-watch:not(.ettube-full) #player-container-id:not(:fullscreen),
          html.ettube-watch:not(.ettube-full) #player-container-id:not(:fullscreen) #player,
          html.ettube-watch:not(.ettube-full) #player-container-id:not(:fullscreen) #movie_player {
            height: calc(100vh - 48px) !important; padding-bottom: 0 !important; }
          html.ettube-watch:not(.ettube-full) #player-container-id:not(:fullscreen) video.html5-main-video {
            height: calc(100vh - 48px) !important; object-fit: contain !important; top: 0 !important; }
        }
        html.ettube-full #player-container-id #player,
        html.ettube-full #player-container-id #movie_player,
        #player-container-id:fullscreen #player,
        #player-container-id:fullscreen #movie_player {
          height: 100vh !important; max-height: none !important; padding-bottom: 0 !important; }
        html:root:root:root:fullscreen video.html5-main-video.html5-main-video,
        html:root:root:root :fullscreen video.html5-main-video.html5-main-video,
        html:root:root:root:fullscreen #player-container-id video.html5-main-video,
        html:root:root:root :fullscreen #movie_player video.html5-main-video,
        html:root:root:root #player-container-id:fullscreen video.html5-main-video,
        html:root:root:root #movie_player:fullscreen video.html5-main-video,
        html.ettube-full:root:root:root #player-container-id video.html5-main-video,
        html.ettube-full:root:root:root #movie_player video.html5-main-video {
          position: fixed !important; left: 0 !important; top: 0 !important; transform: none !important;
          width: 100vw !important; height: 100vh !important; object-fit: fill !important; }
        html.ettube-natural:root:root:root:root:fullscreen #player-container-id video.html5-main-video,
        html.ettube-natural:root:root:root:root :fullscreen #movie_player video.html5-main-video,
        html.ettube-natural:root:root:root:root #player-container-id:fullscreen video.html5-main-video,
        html.ettube-natural:root:root:root:root #movie_player:fullscreen video.html5-main-video,
        html.ettube-full.ettube-natural:root:root:root:root #player-container-id video.html5-main-video,
        html.ettube-full.ettube-natural:root:root:root:root #movie_player video.html5-main-video {
          object-fit: contain !important; }
        ytm-promoted-video-renderer, ytm-promoted-sparkles-web-renderer, ytm-promoted-sparkles-text-search-renderer,
        ytm-companion-slot, ytm-companion-ad-renderer, ad-slot-renderer, ytm-ad-slot-renderer,
        .ytp-ad-overlay-container, .ytp-ad-message-container, #player-ads,
        ytmusic-mealbar-promo-renderer, ytmusic-statement-banner-renderer, ytmusic-upsell-dialog-renderer { display: none !important; }
        /* "Open the app" buttons (the white one beside the search, the row in the side menu): they lead
           out of here, to the apps with adverts. Elie asked to take them away, 23.12.2026. */
        ytmusic-nav-bar a.app-install-link, ytmusic-guide-entry-renderer[ettube-out],
        .mobile-topbar-header-content > ytm-button-renderer:not(.mobile-topbar-header-voice-search-button) { display: none !important; }
        /* YouTube Music on a wide screen: left alone, the cover is blown up over everything and the buttons
           hide. Here the whole cover is on the left and the buttons stay on the right. */
        @media (min-aspect-ratio: 3/2) {
          ytmusic-player-page[player-fullscreened] #main-panel ytmusic-player#player {
            position: fixed !important; left: 0 !important; right: auto !important; top: 0 !important; margin: 0 !important;
            transform: none !important; width: 50vw !important; height: 100vh !important; max-width: none !important; }
          ytmusic-player-page[player-fullscreened] ytmusic-player#player :is(#song-video, #song-image, .player-wrapper, #movie_player, .html5-video-container) {
            position: absolute !important; left: 0 !important; top: 0 !important; margin: 0 !important; transform: none !important;
            width: 100% !important; height: 100% !important; padding: 0 !important; }
          ytmusic-player-page[player-fullscreened] ytmusic-player#player :is(video, #song-image img) {
            position: absolute !important; left: 0 !important; top: 0 !important; transform: none !important;
            width: 100% !important; height: 100% !important; object-fit: contain !important; }
          ytmusic-player-page[player-fullscreened] ytmusic-player-controls#player-controls {
            position: fixed !important; left: 50vw !important; right: 0 !important; top: 0 !important;
            width: 50vw !important; height: 100vh !important; opacity: 1 !important; visibility: visible !important;
            background: none !important; pointer-events: auto !important; }
          ytmusic-player-page[player-fullscreened] ytmusic-player#player,
          ytmusic-player-page[player-fullscreened] ytmusic-player#player * { background-color: transparent !important; }
          ytmusic-player-page[player-fullscreened] #player-controls .metadata-and-progress {
            left: 28px !important; right: 28px !important; width: auto !important; max-width: none !important; }
          ytmusic-player-page[player-fullscreened] #player-controls .metadata-and-progress * { max-width: 100% !important; }
          ytmusic-player-page[player-fullscreened] #player-controls .controls { zoom: 1.4; }
          ytmusic-player-page[player-fullscreened] #main-panel #collapse-button {
            position: fixed !important; top: 10px !important; right: 18px !important; left: auto !important; z-index: 20 !important;
            display: block !important; opacity: 1 !important; visibility: visible !important; pointer-events: auto !important; zoom: 1.3; }
          ytmusic-player-page[player-fullscreened] #player-controls :is(.fullscreen-button, .exit-fullscreen-button) { display: none !important; }
        }
    """.trimIndent()

    /*
     * Runs before the page's own scripts.
     *
     * The site pauses the video the moment the page reports itself hidden. With the phone's screen
     * off the page can be reported hidden while the car screen still shows it, so the page is always
     * told it is visible. The real state and what the video does go to the journal.
     */
    private val pageScript = """
        (function(){
          if (window.__ettube) return; window.__ettube = true;
          var say = function(s){ try { ETJ.ev(String(s)); } catch(e){} };
          var real = null;
          try { real = Object.getOwnPropertyDescriptor(Document.prototype, 'visibilityState'); } catch(e){}
          if (/(^|\.)youtube\.com$/.test(location.hostname)) {
            var mark = function(){
              var d = document.documentElement; if (!d) return;
              var on = location.pathname.indexOf('/watch') === 0 || /\/live$/.test(location.pathname);
              if (d.classList.contains('ettube-watch') !== on) d.classList.toggle('ettube-watch', on);
              var full = !!(document.fullscreenElement || document.webkitFullscreenElement);
              if (d.classList.contains('ettube-full') !== full) d.classList.toggle('ettube-full', full);
              var v = document.querySelector('video.html5-main-video');
              var r = v && v.videoHeight && window.innerHeight ?
                (window.innerWidth / window.innerHeight) / (v.videoWidth / v.videoHeight) : 1;
              var natural = r > 1.5 || r < 0.67;
              if (d.classList.contains('ettube-natural') !== natural) d.classList.toggle('ettube-natural', natural);
            };
            mark(); setInterval(mark, 150);
            window.addEventListener('popstate', mark, true);
            document.addEventListener('fullscreenchange', mark, true);
            document.addEventListener('webkitfullscreenchange', mark, true);
          }
          var realState = function(){ try { return real.get.call(document); } catch(e){ return '?'; } };
          try {
            Object.defineProperty(document, 'hidden', { get: function(){ return false; }, configurable: true });
            Object.defineProperty(document, 'visibilityState', { get: function(){ return 'visible'; }, configurable: true });
            Object.defineProperty(document, 'webkitHidden', { get: function(){ return false; }, configurable: true });
            Object.defineProperty(document, 'webkitVisibilityState', { get: function(){ return 'visible'; }, configurable: true });
          } catch(e){ say('js visibility override failed'); }
          var swallow = function(e){ say('js visibility ' + realState()); e.stopImmediatePropagation(); };
          document.addEventListener('visibilitychange', swallow, true);
          document.addEventListener('webkitvisibilitychange', swallow, true);
          ['play','pause','ended','stalled','error'].forEach(function(n){
            document.addEventListener(n, function(e){
              var v = e.target; if (!v || v.tagName !== 'VIDEO') return;
              say('js video ' + n + ' t=' + Math.round(v.currentTime) + ' real=' + realState() +
                  ((v.muted || v.volume === 0) ? ' silent' : ''));
            }, true);
          });
          /* A video that gets its sound turned on (or off) while playing counts as started (or not). */
          document.addEventListener('volumechange', function(e){
            var v = e.target; if (!v || v.tagName !== 'VIDEO' || v.paused) return;
            say('js video play t=' + Math.round(v.currentTime) + ' real=' + realState() +
                ((v.muted || v.volume === 0) ? ' silent' : ''));
          }, true);
          if (/(^|\.)youtube\.com$/.test(location.hostname)) {
            /* No advertising on YouTube: the list of ads is taken out of what the site receives,
               and an ad that still starts is jumped to its end at once. */
            var keys = ['adPlacements','playerAds','adSlots','adBreakHeartbeatParams'];
            var prune = function(o){
              try {
                if (o && typeof o === 'object') {
                  keys.forEach(function(k){ if (k in o) delete o[k]; });
                  if (o.playerResponse && typeof o.playerResponse === 'object')
                    keys.forEach(function(k){ if (k in o.playerResponse) delete o.playerResponse[k]; });
                }
              } catch(e){}
              return o;
            };
            try { var jp = JSON.parse; JSON.parse = function(){ return prune(jp.apply(this, arguments)); }; } catch(e){}
            try { var rj = Response.prototype.json;
                  Response.prototype.json = function(){ return rj.apply(this, arguments).then(prune); }; } catch(e){}
            try { var first;
                  Object.defineProperty(window, 'ytInitialPlayerResponse', {
                    get: function(){ return first; }, set: function(v){ first = prune(v); }, configurable: true }); } catch(e){}
            var lastAd = 0;
            setInterval(function(){
              try {
                var p = document.querySelector('.ad-showing, .ad-interrupting'); if (!p) return;
                var b = document.querySelector('.ytp-skip-ad-button, .ytp-ad-skip-button, .ytp-ad-skip-button-modern');
                if (b) b.click();
                var v = p.querySelector('video') || document.querySelector('video');
                if (v && isFinite(v.duration) && v.duration > 0 && v.currentTime < v.duration - 0.3) {
                  v.muted = true; v.currentTime = v.duration;
                }
                if (Date.now() - lastAd > 5000) { lastAd = Date.now(); say('js ad skipped'); }
              } catch(e){}
            }, 300);
          }
          /* A video opened from a list starts at once, as on the ordinary site.
             For such a video YouTube's answer comes with an advert, and its servers hold the video back
             for the length of that advert even when it is not shown (5 to 25 seconds of turning wheel,
             measured 17.12.2026). The video's own page, the one a direct visit gets, has no such wait:
             it is asked for at the same moment, and the player is given that answer. If anything here
             fails the site simply goes on as before. Checked with tools/start-test. */
          if (location.hostname === 'm.youtube.com') {
            var watchId = function(){
              if (location.pathname !== '/watch') return null;
              return (location.search.match(/[?&]v=([^&]+)/) || [])[1] || null;
            };
            var answerIn = function(x){
              var i = x.indexOf('"streamingData"'); if (i < 0) return null;
              var at = x.lastIndexOf('ytInitialPlayerResponse', i); if (at < 0) return null;
              var s = x.indexOf('{', at); if (s < 0 || s > i) return null;
              for (var p = s, deep = 0, quoted = false; p < x.length; p++) {
                var c = x.charCodeAt(p);
                if (quoted) { if (c === 92) p++; else if (c === 34) quoted = false; }
                else if (c === 34) quoted = true;
                else if (c === 123) deep++;
                else if (c === 125 && --deep === 0) return JSON.parse(x.slice(s, p + 1));
              }
              return null;
            };
            var turn = 0;
            var quickStart = function(id){
              var mine = ++turn, t0 = Date.now(), answer = null, asked = 0, askedAt = 0, took = 0, given = 0, loads = 0, from = -1, startedAt = 0;
              var ask = function(){
                asked++; askedAt = Date.now(); answer = null;
                fetch(location.href, { credentials: 'same-origin' }).then(function(r){ return r.text(); })
                  .then(function(x){
                    if (mine !== turn) return;
                    took = Date.now() - askedAt;
                    var a = answerIn(x);
                    if (a && a.videoDetails && a.videoDetails.videoId === id) answer = a;
                  }).catch(function(){});
              };
              ask();
              var h = setInterval(function(){
                try {
                  var now = Date.now();
                  if (mine !== turn || now - t0 > 60000) { clearInterval(h); return; }
                  var mp = document.getElementById('movie_player'), v = document.querySelector('video.html5-main-video');
                  if (!mp || !v || !mp.getVideoData || !mp.loadVideoByPlayerVars) return;
                  if ((mp.getVideoData() || {}).video_id !== id) return;
                  if (v.readyState >= 2) {
                    /* Right after the tap this can still be the small preview of the list. */
                    if (now - t0 < 700 || now - given < 150) return;
                    if (from < 0) { from = v.currentTime; startedAt = now; }
                    /* Done only when the picture has really moved on (or the owner paused it). */
                    if (v.paused || Math.abs(v.currentTime - from) > 0.4) {
                      clearInterval(h);
                      say('js start ' + (startedAt - t0) + ' ms, page ' + took + ' ms, given ' + loads);
                      return;
                    }
                    if (now - startedAt < 3000) return;
                  }
                  if (answer) {
                    var a = answer; answer = null; given = now; loads++; from = -1;
                    mp.loadVideoByPlayerVars({ videoId: id, video_id: id, raw_player_response: a });
                  } else if (given && asked < 4 && askedAt < given && now - given > Math.max(1200, took * 2)) ask();
                } catch(e){ clearInterval(h); say('js start failed ' + e); }
              }, 30);
            };
            var lastId = watchId();
            setInterval(function(){
              var id = watchId(); if (id === lastId) return;
              lastId = id; if (id) quickStart(id); else turn++;
            }, 30);
          }
          /* YouTube Music: a Premium offer opens as a window with a see-through layer over the whole page.
             With the offer hidden by the style alone, that layer stayed and swallowed every touch: the
             page looked normal and nothing answered (Elie's phone, 23.12.2026; tools/music-test/offer.js
             shows it). So the offer is answered "no thanks" with its own button, then its window is
             closed, and a layer left over nothing is taken away. Only the names of the site's parts go
             to the journal. */
          if (location.hostname === 'music.youtube.com') {
            var seen = function(e){
              if (!e) return false;
              var r = e.getBoundingClientRect(), s = getComputedStyle(e);
              return s.display !== 'none' && s.visibility !== 'hidden' && r.width > 8 && r.height > 8;
            };
            var isOpen = function(d){
              if (d.opened === true || d.opened === false) return d.opened;
              return d.getAttribute('aria-hidden') !== 'true' && getComputedStyle(d).display !== 'none';
            };
            var tag = function(e){ return e && e.tagName ? e.tagName.toLowerCase() : 'nothing'; };
            var offers = 'ytmusic-upsell-dialog-renderer, ytmusic-mealbar-promo-renderer';
            var kinds = 'tp-yt-paper-dialog, tp-yt-iron-dropdown, ytmusic-dialog';
            var notes = new WeakMap(), bare = 0, cleared = false, touchSaid = 0;
            var tidy = function(){
              try {
                [].slice.call(document.querySelectorAll('ytmusic-popup-container tp-yt-paper-dialog')).forEach(function(d){
                  var note = notes.get(d); if (!note) { note = { rounds: 0, tries: 0 }; notes.set(d, note); }
                  var offer = d.querySelector(offers);
                  if (!isOpen(d) || (!offer && seen(d) && seen(d.firstElementChild))) { note.rounds = 0; note.tries = 0; return; }
                  note.rounds++;
                  /* A window of another kind that is still opening is left alone for a second. */
                  if ((!offer && note.rounds < 3) || note.tries >= 3) return;
                  var what = tag(offer || d.firstElementChild || d), from = offer || d;
                  var no = from.querySelector('#dismiss-button button') || from.querySelector('#dismiss-button a') ||
                    from.querySelector('#dismiss-button yt-button-renderer') || from.querySelector('#dismiss-button') ||
                    from.querySelector('.dismiss-button');
                  if (note.tries++ === 0 && no) { no.click(); say('js offer ' + what + ': no thanks'); return; }
                  if (typeof d.close === 'function') { d.close(); say('js offer ' + what + ': window closed'); }
                });
                var layer = document.querySelector('tp-yt-iron-overlay-backdrop');
                var layerOn = !!layer && (layer.opened === true || layer.classList.contains('opened')) &&
                  getComputedStyle(layer).display !== 'none';
                var open = [].slice.call(document.querySelectorAll(kinds)).filter(isOpen);
                if (layerOn && !open.some(seen)) {
                  if (++bare < 3) return;
                  open.forEach(function(d){ try { if (typeof d.close === 'function') d.close(); } catch(e){} });
                  layer.style.setProperty('pointer-events', 'none', 'important');
                  layer.style.setProperty('opacity', '0', 'important');
                  if (!cleared) say('js cover over nothing taken away, behind it: ' + (open.map(function(d){
                    return tag(d) + '>' + tag(d.firstElementChild); }).join(', ') || 'nothing'));
                  cleared = true;
                } else {
                  if (cleared && layer) { layer.style.removeProperty('pointer-events'); layer.style.removeProperty('opacity'); }
                  bare = 0; cleared = false;
                }
              } catch(e){}
            };
            /* The row "open the app" of the side menu has no mark of its own: it is known by where it leads. */
            var outRows = function(){
              try {
                [].slice.call(document.querySelectorAll('ytmusic-guide-entry-renderer:not([ettube-out])')).forEach(function(e){
                  var d = e.data || (e.polymerController && e.polymerController.data) || (e.inst && e.inst.data);
                  var u = d && d.navigationEndpoint && d.navigationEndpoint.urlEndpoint && d.navigationEndpoint.urlEndpoint.url;
                  if (u && String(u).indexOf('app.music.youtube.com') >= 0) e.setAttribute('ettube-out', '');
                });
              } catch(e){}
            };
            setInterval(outRows, 700);
            setInterval(tidy, 400);
            document.addEventListener('iron-overlay-opened', function(){ setTimeout(tidy, 0); }, true);
            document.addEventListener('yt-popup-opened', function(){ setTimeout(tidy, 0); }, true);
            /* A finger on the layer with no window to see: said once in a while, with what is behind. */
            document.addEventListener('touchstart', function(e){
              try {
                if (tag(e.target) !== 'tp-yt-iron-overlay-backdrop') return;
                var open = [].slice.call(document.querySelectorAll(kinds)).filter(isOpen);
                if (open.some(seen)) return;
                var now = Date.now();
                if (now - touchSaid > 5000) {
                  touchSaid = now;
                  say('js touch on a cover with no window, behind it: ' + (open.map(function(d){
                    return tag(d) + '>' + tag(d.firstElementChild); }).join(', ') || 'nothing'));
                }
                tidy();
              } catch(x){}
            }, true);
          }
          /* "Send to the screen" (the button of the phone's menu). __etNow says what is on now: a video or a
             song of YouTube, or a channel (the channels page answers for itself). While a television is
             chosen (__etCastOn), the phone stays silent and whatever is opened next is handed to the app,
             which sends it to the television; when the owner stops, the phone carries on from second "at".
             When it ends in any other way (at below 0: the television was switched off, or taken by
             someone else), the phone stays silent: it never starts playing by itself. */
          var mainVideo = function(){ return document.querySelector('video.html5-main-video') || document.querySelector('video'); };
          window.__etNow = function(){
            try {
              if (typeof window.etCastInfo === 'function') return window.etCastInfo();
              if (!/(^|\.)youtube\.com$/.test(location.hostname)) return null;
              var mp = document.getElementById('movie_player'), d = (mp && mp.getVideoData && mp.getVideoData()) || {};
              var id = null;
              if (location.pathname === '/watch') id = (location.search.match(/[?&]v=([^&]+)/) || [])[1] || null;
              else if (location.pathname.indexOf('/shorts/') === 0) id = location.pathname.split('/')[2] || null;
              else if (location.hostname === 'music.youtube.com' && d.video_id) id = d.video_id;
              if (!id) return null;
              var v = mainVideo(), live = !!d.isLive;
              return { kind: 'yt', ok: true, id: id, list: (location.search.match(/[?&]list=([^&]+)/) || [])[1] || '',
                       t: (v && !live && isFinite(v.currentTime)) ? Math.floor(v.currentTime) : 0 };
            } catch(e){ return null; }
          };
          var castSent = '';
          window.__etCastOn = function(on, key, at){
            window.__etCasting = !!on; castSent = on ? (key || '') : '';
            try {
              if (typeof window.etCastMode === 'function') { window.etCastMode(!!on, at >= 0); return; }
              var v = mainVideo(); if (!v) return;
              /* The video that goes to the television stops here, with or without sound (opened straight from
                 an address, the site starts it silent). Only the silent previews of the lists are left alone. */
              if (on) { if (!v.muted || window.__etNow()) v.pause(); return; }
              if (!(at >= 0)) return;
              if (at > 0 && isFinite(v.duration) && at < v.duration - 3) v.currentTime = at;
              v.play();
            } catch(e){}
          };
          /* Only the page itself speaks for what is on. The small frames inside it (a sign-in, an advert) run
             this script too and share the app's ear: one of them saying "nothing here" would take the strip away. */
          var castCan = null, castTop = false;
          try { castTop = window.top === window; } catch(e){}
          if (castTop) setInterval(function(){
            try {
              if (!window.ETJ || !ETJ.cast) return;
              /* The strip "send to the screen" is on the phone only while something that can be sent is on the page. */
              var now = window.__etNow(), can = !!(now && now.ok);
              if (can !== castCan && ETJ.castCan) { castCan = can; ETJ.castCan(can); }
              if (!window.__etCasting || typeof window.etCastMode === 'function') return;
              var v = mainVideo();
              /* The television plays it, not the phone. The small silent previews of the lists are left alone. */
              if (v && !v.paused && (now || (!v.muted && v.volume > 0))) v.pause();
              if (!now || now.kind !== 'yt') return;
              var key = 'yt:' + now.id;
              if (key === castSent) return;
              castSent = key; now.t = 0;
              ETJ.cast(JSON.stringify(now));
            } catch(e){}
          }, 400);
          /* Media buttons (steering wheel, headset): next and previous song or channel, play, pause. */
          window.__etMedia = function(cmd){
            try {
              if (typeof window.etLive === 'function') { window.etLive(cmd); return; }
              var v = document.querySelector('video');
              if (cmd === 'play') { if (v) v.play(); return; }
              if (cmd === 'pause') { if (v) v.pause(); return; }
              if (!/(^|\.)youtube\.com$/.test(location.hostname)) return;
              var mp = document.getElementById('movie_player'), before = location.href;
              if (location.hostname === 'music.youtube.com') {
                /* The player's own queue: none of the page changes below, they would close the song. */
                if (cmd === 'next') mp.nextVideo();
                else if (cmd === 'prev') { if (v && v.currentTime > 5) v.currentTime = 0; else mp.previousVideo(); }
                return;
              }
              if (cmd === 'next') {
                try { mp.nextVideo(); } catch(e){}
                setTimeout(function(){
                  if (location.href !== before) return;
                  var cur = (location.search.match(/[?&]v=([^&]+)/) || [])[1];
                  var a = [].slice.call(document.querySelectorAll('a[href*="/watch?v="]'))
                    .filter(function(x){ return !cur || x.href.indexOf(cur) < 0; })[0];
                  if (a) a.click();
                }, 1500);
              } else if (cmd === 'prev') {
                if (v && v.currentTime > 5) { v.currentTime = 0; return; }
                try { mp.previousVideo(); } catch(e){}
                setTimeout(function(){ if (location.href === before) history.back(); }, 1500);
              }
            } catch(e){}
          };
          /* What is playing, for the car's own music card and the phone's notification: name, artist,
             picture, length. YouTube and YouTube Music tell the browser themselves; the same is handed
             to the app. It goes to the phone's media session only, never to the journal. */
          if (/(^|\.)youtube\.com$/.test(location.hostname)) {
            var lastMeta = '', metaSent = 0;
            setInterval(function(){
              try {
                if (!window.ETJ || !ETJ.meta) return;
                var v = document.querySelector('video.html5-main-video') || document.querySelector('video'); if (!v) return;
                /* The small silent previews of the lists are not what is playing. */
                if (v.muted || v.volume === 0) return;
                if (document.querySelector('.ad-showing, .ad-interrupting')) return;
                var m = navigator.mediaSession && navigator.mediaSession.metadata, t = '', a = '', art = '';
                if (m) {
                  t = m.title || ''; a = m.artist || '';
                  if (m.artwork && m.artwork.length) art = m.artwork[m.artwork.length - 1].src || '';
                }
                if (!t) {
                  var mp = document.getElementById('movie_player'), d = mp && mp.getVideoData && mp.getVideoData();
                  if (d && d.title) {
                    t = d.title; a = a || d.author || '';
                    if (!art && d.video_id) art = 'https://i.ytimg.com/vi/' + d.video_id + '/hqdefault.jpg';
                  }
                }
                if (!t) return;
                var o = { t: t, a: a, p: art, d: isFinite(v.duration) ? Math.round(v.duration * 1000) : 0,
                          playing: !v.paused && !v.ended };
                var key = JSON.stringify(o);
                if (key === lastMeta && Date.now() - metaSent < 10000) return;
                lastMeta = key; metaSent = Date.now(); o.pos = Math.round(v.currentTime * 1000);
                ETJ.meta(JSON.stringify(o));
              } catch(e){}
            }, 1000);
          }
          setInterval(function(){
            var v = document.querySelector('video'); if (!v) return;
            say('js tick t=' + Math.round(v.currentTime) + ' paused=' + v.paused + ' real=' + realState());
          }, 10000);
        })();
    """.trimIndent()

    private lateinit var root: FrameLayout
    private lateinit var web: CarWebView
    private lateinit var navBar: LinearLayout
    private val navTabs = ArrayList<TextView>()

    /** "Send to the screen": the strip above the menu, on the phone only (see CastUi.kt). */
    private lateinit var cast: CastUi
    private var keyboardOpen = false
    private val handler = Handler(Looper.getMainLooper())

    // The view YouTube hands over when its own full-screen button is pressed.
    private var fullView: View? = null
    private var fullCallback: WebChromeClient.CustomViewCallback? = null

    /*
     * A partial wake lock keeps the processor and the network running for as long as the app is in
     * use, and is let go when the app really leaves the screen.
     */
    private var wakeLock: PowerManager.WakeLock? = null
    private var webPaused = false

    /*
     * Counters that make loops impossible. Whatever the phone or Android Auto does in answer, the
     * black screen is opened a handful of times per session at most, never twice within ten seconds,
     * and the phone is woken a limited number of times, never twice within three seconds.
     */
    private var dimLaunches = 0
    private var lastDimLaunch = 0L
    private var wakeUps = 0
    private var lastWakeUp = 0L

    /** True while the app is in use on the car screen; false once it has really left it. */
    private var onCarSession = false

    /*
     * Sound in the background. When the app leaves the car screen while something is playing (the
     * navigation is opened, or the car starts moving and Android Auto hides the app), the picture is
     * gone and the sound goes on. It stops when the car is disconnected, or with the pause button.
     */
    private var playing = false
    private var soundOnly = false
    private var userPaused = false

    private val keepSound = Runnable {
        if (soundOnly && !userPaused) web.evaluateJavascript(
            "document.querySelectorAll('video').forEach(function(v){try{if(v.paused&&!v.ended)v.play()}catch(e){}})",
            null
        )
    }

    /** A while after leaving the screen: is the sound really still on? The journal and the buttons are told. */
    private val checkSound = Runnable {
        if (soundOnly) web.evaluateJavascript(
            "(function(){var v=document.querySelector('video');return v?(v.paused?'paused':'playing'):'none'})()"
        ) { answer ->
            Journal.add("sound in the background: $answer")
            if (soundOnly && !answer.contains("playing") && !answer.contains("none")) setPlayback(false)
        }
    }

    private val displays = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY || !wasOnCar) return
            // Android Auto opens and closes other small screens of its own all the time (one per
            // app). Only the screen this app was really shown on counts as "the car is gone".
            if (displayId != carDisplay) {
                Journal.add("another screen removed ($displayId), ours is $carDisplay: nothing to do")
                return
            }
            Journal.add("car screen removed ($displayId): sound off")
            stopSound()
        }
    }

    /** True when the app was last shown on the car screen. */
    private var wasOnCar = false

    /** Just opened or brought back on screen: the moment to ask about a waiting update. */
    private var cameBack = false

    /** The number of the car screen the app was last shown on (-1: never on a car screen). */
    private var carDisplay = -1

    /** Paused for ten minutes with nobody looking: the background sound is let go completely. */
    private val idleStop = Runnable {
        if (soundOnly && !playing) {
            Journal.add("paused for long in the background: sound off")
            stopSound()
        }
    }

    private fun stopSound() {
        soundOnly = false
        // At once, not when the page answers: nothing may start the sound again behind this.
        userPaused = true
        setPlayback(false)
        handler.removeCallbacks(keepSound)
        handler.removeCallbacks(checkSound)
        handler.removeCallbacks(idleStop)
        web.evaluateJavascript(
            "document.querySelectorAll('video').forEach(function(v){try{v.pause()}catch(e){}})",
            null
        )
        PlaybackService.stop(this)
    }

    private val flushJournal = object : Runnable {
        override fun run() {
            Journal.flush(this@MainActivity)
            handler.postDelayed(this, 8000)
        }
    }

    /** Closes the black phone screen once the app has really left the car screen. */
    private val closeDim = Runnable {
        // Replaced by a newer screen in the car: the black phone screen is that one's now.
        if (MediaHub.holds(this)) {
            Journal.add("closing dim: app left the screen")
            DimActivity.current?.finish()
        }
    }

    private val openDim = Runnable { showDimOnPhone() }

    private val screenEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Journal.add("broadcast ${intent.action?.substringAfterLast('.')} ${state()}")
            if (intent.action == Intent.ACTION_SCREEN_OFF) wakePhoneAgain()
        }
    }

    private inner class Bridge {
        /** The last video watched, for the home page's "carry on" card. It never leaves the phone. */
        @JavascriptInterface
        fun last(): String = try {
            getSharedPreferences("app", MODE_PRIVATE).getString("last_watch", "") ?: ""
        } catch (e: Exception) {
            ""
        }

        @JavascriptInterface
        fun ev(text: String) {
            // The media buttons need to know whether something is playing.
            // Silent videos (the small previews on the home page) are not music: they do not count.
            if (text.startsWith("js video play")) handler.post { setPlayback(!text.endsWith(" silent")) }
            // A pause that comes because the picture got hidden is not the owner's: it does not count.
            else if (text.startsWith("js video pause") && text.contains("real=hidden")) Unit
            else if (text.startsWith("js video pause") || text.startsWith("js video ended")) handler.post { setPlayback(false) }
            Journal.add(if (text.length > 120) text.substring(0, 120) else text)
        }

        /** What is playing (name, artist, picture), for the car's music card. Never to the journal. */
        @JavascriptInterface
        fun meta(json: String) {
            if (json.length < 4000 && MediaHub.holds(this@MainActivity)) MediaHub.meta(json)
        }

        /** Something new was opened while a television is chosen: it goes to the television. */
        @JavascriptInterface
        fun cast(json: String) {
            if (json.length < 4000) handler.post { cast.fromPage(json) }
        }

        /** A video, a song or a channel that can be sent is on the page (or no longer): the strip follows. */
        @JavascriptInterface
        fun castCan(can: Boolean) {
            handler.post { cast.pageHas(can) }
        }
    }

    private fun displayId(): Int {
        @Suppress("DEPRECATION")
        return windowManager.defaultDisplay.displayId
    }

    private fun state(): String {
        val power = getSystemService(POWER_SERVICE) as PowerManager
        val guard = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        @Suppress("DEPRECATION")
        val display = windowManager.defaultDisplay
        return "display=${display.displayId} dstate=${display.state} interactive=${power.isInteractive} " +
            "locked=${guard.isKeyguardLocked}"
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dimDismissed = false
        Journal.add("onCreate ${state()} saved=${savedInstanceState != null}")
        // The size of the screen the app is on (the car's, in the car): decides how big things must be.
        resources.displayMetrics.let {
            Journal.add("screen ${it.widthPixels}x${it.heightPixels} px dpi=${it.densityDpi} version=${versionName()}")
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // The window may reach under the camera hole. The pages are kept clear of it by the padding
        // below; only a full-screen picture goes there.
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        web = CarWebView(this)
        root.addView(
            web,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        cast = CastUi(this, root, web) { layoutNav() }
        buildSwitch()
        setContentView(root)
        buildSession()

        // Android 15 draws apps under the system bars. Keep the page clear of them and of the keyboard.
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(
                    WindowInsets.Type.systemBars() or
                        WindowInsets.Type.displayCutout() or
                        WindowInsets.Type.ime()
                )
                // A full-screen picture on the phone covers everything: no room is kept for the bars.
                if (coversPhone()) v.setPadding(0, 0, 0, 0) else v.setPadding(i.left, i.top, i.right, i.bottom)
                // While typing (a search), the switch stays out of the way of the text.
                keyboardOpen = insets.isVisible(WindowInsets.Type.ime())
                showSwitch()
            } else {
                @Suppress("DEPRECATION")
                if (coversPhone()) v.setPadding(0, 0, 0, 0) else v.setPadding(
                    insets.systemWindowInsetLeft,
                    insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight,
                    insets.systemWindowInsetBottom
                )
            }
            insets
        }

        web.setBackgroundColor(Color.BLACK)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            loadWithOverviewMode = true
            useWideViewPort = true
            // The site and the Google sign-in page treat an embedded WebView as a lesser browser.
            // Without the WebView markers they serve what a normal mobile browser gets.
            userAgentString = userAgentString
                .replace("; wv", "")
                .replace(Regex(" Build/[^;)]+"), "")
                .replace(" Version/4.0", "")
        }
        // Same reason: by default a WebView adds the app's package name to every request.
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                WebSettingsCompat.setRequestedWithHeaderOriginAllowList(web.settings, emptySet())
            }
        } catch (e: Exception) {
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)

        web.addJavascriptInterface(Bridge(), "ETJ")
        var scriptAtStart = false
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                WebViewCompat.addDocumentStartJavaScript(web, pageScript, setOf("*"))
                scriptAtStart = true
            }
        } catch (e: Exception) {
        }
        Journal.add("page script at document start=$scriptAtStart")

        try {
            val power = getSystemService(POWER_SERVICE) as PowerManager
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ettube:playback").apply {
                setReferenceCounted(false)
            }
        } catch (e: Exception) {
        }

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                // Web pages stay here. Anything else (intent://, market://, vnd.youtube:) would try
                // to leave for another app on the phone, which is not what a car screen wants.
                val scheme = request.url.scheme ?: ""
                if (request.isForMainFrame && pickAccount(request.url)) return true
                return scheme != "http" && scheme != "https"
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val host = request.url.host ?: return null
                if (adHosts.any { host == it || host.endsWith(".$it") }) {
                    return WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
                }
                return null
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                markSwitch(url)
                if (url.startsWith("https://m.youtube.com/watch")) {
                    getSharedPreferences("app", MODE_PRIVATE).edit().putString("last_watch", url).apply()
                }
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                markSwitch(url)
                // Another page: the name of what played on the one before is no longer true.
                MediaHub.clear()
                // Older WebViews cannot run a script before the page: this is the next best moment.
                if (!scriptAtStart) web.evaluateJavascript(pageScript, null)
                // A new page has nothing to send until it says so itself.
                cast.pageHas(false)
            }

            override fun onPageCommitVisible(view: WebView, url: String) {
                applyWideScreenCss()
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (!scriptAtStart) web.evaluateJavascript(pageScript, null)
                applyWideScreenCss()
                cast.pageLoaded()
                // The site's name only, never the page.
                Journal.add("page finished ${android.net.Uri.parse(url).host}")
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: android.webkit.WebResourceError
            ) {
                if (request.isForMainFrame) Journal.add("page failed code=${error.errorCode}")
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (fullView != null) {
                    callback.onCustomViewHidden()
                    return
                }
                Journal.add("full screen on")
                fullView = view
                fullCallback = callback
                view.setBackgroundColor(Color.BLACK)
                root.addView(
                    view,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                web.visibility = View.GONE
                showSwitch()
                coverPhone()
            }

            override fun onHideCustomView() {
                leaveFullScreen()
            }

            // Without this the WebView shows a grey "play" picture before a video starts.
            override fun getDefaultVideoPoster(): Bitmap {
                return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            }
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenEvents, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenEvents, filter)
        }

        try {
            (getSystemService(DISPLAY_SERVICE) as DisplayManager).registerDisplayListener(displays, handler)
        } catch (e: Exception) {
        }

        if (savedInstanceState == null) {
            web.loadUrl(startUrl(intent))
        } else {
            web.restoreState(savedInstanceState)
        }
        handler.postDelayed(flushJournal, 4000)
    }

    /** The home page, unless a test asked for one of the app's own pages or a YouTube page. */
    private fun startUrl(intent: Intent?): String {
        val asked = intent?.dataString ?: return home
        val allowed = asked.startsWith("https://m.youtube.com/") ||
            asked.startsWith("https://www.youtube.com/") ||
            asked.startsWith(music) ||
            asked.startsWith("https://et-tube.pages.dev/") ||
            asked.startsWith("https://accounts.google.com/")
        return if (allowed) asked else home
    }

    /*
     * Google's page is about to ask for an e-mail address. On the phone, Android's own list of the
     * Google accounts already on it is shown instead, and the page opens with the chosen one filled
     * in. The password, or the approval on the phone, stays between the owner and Google.
     */
    private val PICK_ACCOUNT = 21
    private var signInPage: String? = null
    private var typeItInstead = false

    private fun pickAccount(url: android.net.Uri): Boolean {
        if (url.host != "accounts.google.com" || url.path?.endsWith("/signin/identifier") != true) return false
        if (displayId() != Display.DEFAULT_DISPLAY || url.getQueryParameter("Email") != null) return false
        if (typeItInstead) {
            typeItInstead = false
            return false
        }
        if (signInPage != null) return true
        return try {
            @Suppress("DEPRECATION")
            startActivityForResult(
                AccountManager.newChooseAccountIntent(null, null, arrayOf("com.google"), null, null, null, null),
                PICK_ACCOUNT
            )
            signInPage = url.toString()
            Journal.add("sign in: list of accounts shown")
            true
        } catch (e: Exception) {
            Journal.add("sign in: no list ${e.javaClass.simpleName}")
            false
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_ACCOUNT) return
        val page = signInPage ?: return
        signInPage = null
        val email = data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
        if (resultCode == RESULT_OK && !email.isNullOrBlank()) {
            // Never the address itself in the journal.
            Journal.add("sign in: account chosen")
            web.loadUrl(android.net.Uri.parse(page).buildUpon().appendQueryParameter("Email", email).build().toString())
        } else {
            // Closed without choosing: Google's page as it is, to type another address.
            Journal.add("sign in: no account chosen")
            typeItInstead = true
            web.loadUrl(page)
            handler.postDelayed({ typeItInstead = false }, 5000)
        }
    }

    private fun applyWideScreenCss() {
        val js = "(function(){if(document.getElementById('ettube-style'))return;" +
            "var s=document.createElement('style');s.id='ettube-style';" +
            "s.textContent=" + org.json.JSONObject.quote(wideScreenCss) + ";" +
            "document.documentElement.appendChild(s);})()"
        web.evaluateJavascript(js, null)
    }

    /*
     * The power button was pressed while the car screen is playing. A sleeping phone stops the app
     * and the picture in the car with it, so the phone is woken straight back, onto the black
     * screen: for the owner the phone still looks switched off, and the car keeps playing.
     * A long press on the black screen gives the phone back and ends this.
     */
    private fun wakePhoneAgain() {
        if (isFinishing || isDestroyed) return
        if (!onCarSession || dimDismissed || displayId() == Display.DEFAULT_DISPLAY) return
        val now = SystemClock.elapsedRealtime()
        if (wakeUps >= 60 || now - lastWakeUp < 3000) return
        wakeUps++
        lastWakeUp = now
        try {
            val power = getSystemService(POWER_SERVICE) as PowerManager
            @Suppress("DEPRECATION")
            val lock = power.newWakeLock(
                PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "ettube:wake"
            )
            lock.acquire(4000)
            Journal.add("woke the phone again ($wakeUps)")
        } catch (e: Exception) {
            Journal.add("wake failed ${e.javaClass.simpleName}")
        }
    }

    /* On the car screen only: puts the black keep-awake screen on the phone. */
    private fun showDimOnPhone() {
        if (isFinishing || isDestroyed) return
        if (displayId() == Display.DEFAULT_DISPLAY) return
        if (dimDismissed || DimActivity.current != null) return
        val now = SystemClock.elapsedRealtime()
        if (dimLaunches >= 6 || (dimLaunches > 0 && now - lastDimLaunch < 10000)) return
        dimLaunches++
        lastDimLaunch = now
        try {
            val options = ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY)
            val intent = Intent(this, DimActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            startActivity(intent, options.toBundle())
            Journal.add("dim asked ${state()}")
        } catch (e: Exception) {
            Journal.add("dim failed ${e.javaClass.simpleName}")
        }
    }

    private fun leaveFullScreen() {
        val view = fullView ?: return
        Journal.add("full screen off")
        root.removeView(view)
        fullView = null
        web.visibility = View.VISIBLE
        try {
            fullCallback?.onCustomViewHidden()
        } catch (e: Exception) {
        }
        fullCallback = null
        showSwitch()
        coverPhone()
    }

    /* A picture in full screen on the phone itself. The car screen has no bars of its own to hide. */
    private fun coversPhone() = fullView != null && displayId() == Display.DEFAULT_DISPLAY

    private var barsHidden = false

    /*
     * Full screen on the phone covers the whole phone: the clock bar and the buttons bar go away and
     * the picture reaches every edge, like in any video app. A swipe from an edge shows the bars for
     * a moment. Before this (Elie, 23.12.2026) full screen kept the clock on top, a black strip
     * beside the camera and a band at the bottom. Called whenever full screen starts or ends, and
     * when the window comes back or changes shape.
     */
    private fun coverPhone() {
        val cover = coversPhone()
        if (cover == barsHidden && !cover) return
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                window.insetsController?.let {
                    if (cover) {
                        it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        it.hide(WindowInsets.Type.systemBars())
                    } else {
                        it.show(WindowInsets.Type.systemBars())
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = if (cover) {
                    View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                } else View.SYSTEM_UI_FLAG_VISIBLE
            }
            if (cover != barsHidden) Journal.add("phone bars ${if (cover) "hidden" else "back"}")
            barsHidden = cover
        } catch (e: Exception) {
            Journal.add("phone bars failed ${e.javaClass.simpleName}")
        }
        root.requestApplyInsets()
    }

    /*
     * The buttons on the steering wheel (and on a headset) reach the app through a media session:
     * next and previous change the song on YouTube or the channel on the live page.
     */
    private var session: MediaSession? = null

    private fun buildSession() {
        session = MediaHub.get(this)
        takeButtons()
        setPlayback(false)
    }

    /** The buttons go to the screen that was opened, or brought back to the front, last. */
    private fun takeButtons() {
        if (MediaHub.holds(this)) return
        MediaHub.take(this) { cmd -> media(cmd) }
        MediaHub.state(playing)
    }

    /*
     * Android Auto sends the steering wheel buttons to a music source only. The app is one only while
     * it is on the car screen: switched on for good, its icon opened Android Auto's music view
     * instead of this screen (seen in the lab, 23.12.2026).
     */
    private fun carMusicSource(on: Boolean) {
        try {
            val service = android.content.ComponentName(this, CarMediaService::class.java)
            val want = if (on) android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            if (packageManager.getComponentEnabledSetting(service) == want) return
            packageManager.setComponentEnabledSetting(service, want, android.content.pm.PackageManager.DONT_KILL_APP)
            Journal.add("car music source ${if (on) "on" else "off"}")
        } catch (e: Exception) {
            Journal.add("car music source failed ${e.javaClass.simpleName}")
        }
    }

    private fun media(cmd: String) {
        Journal.add("media key $cmd")
        if (cmd == "pause") userPaused = true else if (cmd == "play") userPaused = false
        web.evaluateJavascript("window.__etMedia&&window.__etMedia('$cmd')", null)
    }

    private fun setPlayback(playing: Boolean) {
        this.playing = playing
        handler.removeCallbacks(idleStop)
        if (playing) {
            userPaused = false
            // The first sound also starts the service that lets it go on in the background.
            PlaybackService.token = session?.sessionToken
            PlaybackService.start(this)
        } else if (soundOnly) {
            handler.postDelayed(idleStop, 10 * 60 * 1000L)
        }
        if (MediaHub.holds(this)) MediaHub.state(playing)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    /*
     * The menu: home, YouTube, live channels, music. Down the right side on a wide screen (the car),
     * along the bottom on a phone held upright. Deep blue with warm gold, like the app's own pages ("midnight blue").
     */
    private fun buildSwitch() {
        val names = listOf("בית", "YouTube", "הספרייה", "טלוויזיה", "סרטים", "מוזיקה")
        val icons = listOf(R.drawable.ic_home, R.drawable.ic_tube, R.drawable.ic_library, R.drawable.ic_tv, R.drawable.ic_film, R.drawable.ic_music)
        val urls = listOf(home, tube, library, live, films, music)
        navBar = LinearLayout(this).apply {
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER
            setBackgroundColor(0xFF091120.toInt())
        }
        for (i in names.indices) {
            val t = TextView(this).apply {
                text = names[i]
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                gravity = Gravity.CENTER
                setCompoundDrawablesWithIntrinsicBounds(0, icons[i], 0, 0)
                compoundDrawablePadding = dp(2)
                setPadding(0, dp(7), 0, dp(5))
                setOnClickListener {
                    Journal.add("switch to ${android.net.Uri.parse(urls[i]).host} menu=$i")
                    if (fullView != null) leaveFullScreen()
                    web.loadUrl(urls[i])
                }
            }
            navTabs.add(t)
            navBar.addView(t)
        }
        root.addView(navBar)
        layoutNav()
        markSwitch(home)
    }

    /* Puts the menu on the side or at the bottom, and keeps the page clear of it. */
    private fun layoutNav() {
        val c = resources.configuration
        val side = c.screenWidthDp > c.screenHeightDp && c.screenWidthDp >= 600
        val shown = fullView == null && !keyboardOpen
        val thick = dp(if (side) 86 else 60)
        navBar.visibility = if (shown) View.VISIBLE else View.GONE
        navBar.orientation = if (side) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        navBar.layoutParams = FrameLayout.LayoutParams(
            if (side) thick else ViewGroup.LayoutParams.MATCH_PARENT,
            if (side) ViewGroup.LayoutParams.MATCH_PARENT else thick,
            if (side) Gravity.RIGHT else Gravity.BOTTOM
        )
        for (t in navTabs) {
            t.textSize = if (side) 12f else 11f
            t.layoutParams = if (side) {
                LinearLayout.LayoutParams(dp(76), dp(66)).apply { topMargin = dp(4); bottomMargin = dp(4) }
            } else {
                LinearLayout.LayoutParams(0, dp(50), 1f).apply { leftMargin = dp(3); rightMargin = dp(3) }
            }
        }
        // "Send to the screen": a strip above the bottom menu (beside the side one), on the phone's own screen
        // only. There is nothing to send to from a car, so the car never shows it.
        val castShown = shown && displayId() == Display.DEFAULT_DISPLAY
        val castRoom = cast.place(side, if (shown) thick else 0, castShown)
        (web.layoutParams as FrameLayout.LayoutParams).apply {
            rightMargin = if (shown && side) thick else 0
            bottomMargin = (if (shown && !side) thick else 0) + castRoom
        }
        web.requestLayout()
    }

    /* Lights the entry of the menu that matches the page on screen. */
    private fun markSwitch(url: String?) {
        val on = when {
            url == null -> 1
            url.startsWith("https://et-tube.pages.dev/live") -> 3
            url.startsWith("https://et-tube.pages.dev/films") -> 4
            url.startsWith("https://et-tube.pages.dev/") -> 0
            url.startsWith(music) -> 5
            url.contains("/feed/library") || url.contains("/feed/you") || url.contains("/feed/playlists") ||
                url.contains("/feed/history") || url.contains("/playlist?list=") -> 2
            else -> 1
        }
        navTabs.forEachIndexed { i, v ->
            val colour = if (i == on) 0xFFF2B544.toInt() else 0xFF8EA0BF.toInt()
            v.setTextColor(colour)
            v.compoundDrawableTintList = android.content.res.ColorStateList.valueOf(colour)
            v.background = if (i == on) GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(0x29F2B544)
            } else null
        }
    }

    private fun showSwitch() {
        layoutNav()
    }

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        if (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP || keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (displayId() == Display.DEFAULT_DISPLAY && cast.louder(keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP)) return true
            return super.onKeyDown(keyCode, event)
        }
        when (keyCode) {
            android.view.KeyEvent.KEYCODE_MEDIA_NEXT,
            android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
            android.view.KeyEvent.KEYCODE_CHANNEL_UP,
            android.view.KeyEvent.KEYCODE_DPAD_UP -> { media("next"); return true }
            android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            android.view.KeyEvent.KEYCODE_MEDIA_REWIND,
            android.view.KeyEvent.KEYCODE_CHANNEL_DOWN,
            android.view.KeyEvent.KEYCODE_DPAD_DOWN -> { media("prev"); return true }
            android.view.KeyEvent.KEYCODE_MEDIA_PLAY -> { media("play"); return true }
            android.view.KeyEvent.KEYCODE_MEDIA_PAUSE,
            android.view.KeyEvent.KEYCODE_MEDIA_STOP -> { media("pause"); return true }
            android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                media(if (playing) "pause" else "play"); return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: android.view.KeyEvent): Boolean {
        // The press went to the television's volume: its release is not for the phone's own volume either.
        if ((keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP || keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN) &&
            displayId() == Display.DEFAULT_DISPLAY && cast.hasVolume()
        ) return true
        return super.onKeyUp(keyCode, event)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            cast.closeSheet() -> Unit
            fullView != null -> leaveFullScreen()
            web.canGoBack() -> web.goBack()
            else -> moveTaskToBack(true)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Opened again from the launcher: a new session.
        dimDismissed = false
        dimLaunches = 0
        wakeUps = 0
        setIntent(intent)
        Journal.add("onNewIntent ${state()}")
        // Opened again with a page address (the automatic tests do this): show that page.
        if (intent.dataString != null) web.loadUrl(startUrl(intent))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onStart() {
        super.onStart()
        Journal.add("onStart ${state()}")
        cameBack = true
        takeButtons()
        onCarSession = displayId() != Display.DEFAULT_DISPLAY
        handler.removeCallbacks(closeDim)
        handler.removeCallbacks(keepSound)
        handler.removeCallbacks(checkSound)
        handler.removeCallbacks(idleStop)
        // Thrown back onto the phone because the car was disconnected: the sound ends there.
        if (wasOnCar && !onCarSession && PlaybackService.running) {
            Journal.add("moved from the car to the phone: sound off")
            stopSound()
        } else if (soundOnly) {
            Journal.add("back on screen: picture again")
        }
        soundOnly = false
        wasOnCar = onCarSession
        carMusicSource(onCarSession)
        if (onCarSession) carDisplay = displayId()
        // Opened on the phone itself: the black screen that kept it awake for the car goes away.
        else DimActivity.current?.finish()
        // The page is never told that its window got hidden, so its sound can go on in the background.
        web.keepVisible = true
        // Six hours at most, so a forgotten session can never drain the battery for days.
        try {
            wakeLock?.acquire(6 * 60 * 60 * 1000L)
        } catch (e: Exception) {
        }
        if (webPaused) {
            web.onResume()
            webPaused = false
        }
        if (!onCarSession) cast.cameBack()
    }

    override fun onResume() {
        super.onResume()
        Journal.add("onResume ${state()}")
        // On the car screen the app stays in front of the phone's lock screen; on the phone it does not.
        if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(displayId() != Display.DEFAULT_DISPLAY)
        handler.removeCallbacks(openDim)
        handler.postDelayed(openDim, 1500)
        // Updates and notifications are offered on the phone only, never on the car screen.
        if (displayId() == Display.DEFAULT_DISPLAY) {
            askForNotifications()
            Updater.check(this, cameBack, intent?.getStringExtra("ettube_update_info"))
            cameBack = false
            intent?.removeExtra("ettube_update_info")
        }
    }

    /*
     * The notification is where the music is paused when the app is not on screen. Android 13 and
     * later only shows it if the owner agrees, and he is asked once.
     */
    private fun askForNotifications(): Boolean {
        if (Build.VERSION.SDK_INT < 33) return false
        val prefs = getSharedPreferences("ettube", MODE_PRIVATE)
        if (prefs.getBoolean("asked_notifications", false)) return false
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return false
        prefs.edit().putBoolean("asked_notifications", true).apply()
        try {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
            Journal.add("asked for notifications")
        } catch (e: Exception) {
        }
        return true
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }

    override fun onPause() {
        Journal.add("onPause ${state()}")
        handler.removeCallbacks(openDim)
        super.onPause()
    }

    override fun onStop() {
        val power = getSystemService(POWER_SERVICE) as PowerManager
        val phoneScreenOn = power.isInteractive
        val onPhone = displayId() == Display.DEFAULT_DISPLAY
        Journal.add("onStop ${state()}")
        // What was sent to a television goes on there by itself; the phone only lets go of its line.
        if (onPhone) cast.wentAway()
        // False when the app was opened in the car while it was open here: the new screen is already
        // on. What is shared (the music source, the sound service) is that one's, and this one is silent.
        val inCharge = MediaHub.holds(this)
        if (inCharge && (onPhone || phoneScreenOn)) carMusicSource(false)
        if (!onPhone && !phoneScreenOn) {
            // On the car screen, stopped because the phone's screen went off: playback is left alone.
        } else if (inCharge && playing && !userPaused && PlaybackService.running) {
            /*
             * Left the screen while something with sound is playing (another app was opened, the
             * phone's screen was switched off, the navigation took the car screen): the picture is
             * gone, the sound goes on. The notification and the media buttons stop it.
             */
            Journal.add("left the screen: sound stays on")
            soundOnly = true
            onCarSession = false
            handler.postDelayed(closeDim, 3000)
            // If the player stopped itself because its picture is hidden, it is started again.
            handler.postDelayed(keepSound, 1500)
            handler.postDelayed(keepSound, 5000)
            handler.postDelayed(checkSound, 9000)
        } else if (phoneScreenOn || onPhone) {
            /*
             * Stopped with the phone's screen on: the app really left the screen (the car started
             * moving, or another app was opened). The video stops, and so does everything else.
             */
            web.evaluateJavascript(
                "document.querySelectorAll('video').forEach(function(v){try{v.pause()}catch(e){}})",
                null
            )
            web.onPause()
            webPaused = true
            onCarSession = false
            if (inCharge) PlaybackService.stop(this)
            try {
                if (wakeLock?.isHeld == true) wakeLock?.release()
            } catch (e: Exception) {
            }
            handler.postDelayed(closeDim, 3000)
        }
        CookieManager.getInstance().flush()
        Journal.flush(this)
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        Journal.add("focus=$hasFocus")
        if (hasFocus) coverPhone()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        Journal.add(
            "config ${newConfig.screenWidthDp}x${newConfig.screenHeightDp}dp " +
                "orientation=${newConfig.orientation} ${state()}"
        )
        layoutNav()
        coverPhone()
    }

    override fun onDestroy() {
        Journal.add("onDestroy finishing=$isFinishing")
        Updater.forget(this)
        handler.removeCallbacksAndMessages(null)
        try {
            unregisterReceiver(screenEvents)
        } catch (e: Exception) {
        }
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (e: Exception) {
        }
        try {
            (getSystemService(DISPLAY_SERVICE) as DisplayManager).unregisterDisplayListener(displays)
        } catch (e: Exception) {
        }
        // The session belongs to the whole app (the car holds on to it): it is only told nothing plays.
        soundOnly = false
        val inCharge = MediaHub.holds(this)
        setPlayback(false)
        MediaHub.leave(this)
        if (inCharge) {
            PlaybackService.stop(this)
            carMusicSource(false)
            DimActivity.current?.finish()
        } else {
            // A newer screen took over (the app was open on the phone and then opened in the car, or
            // the other way round): the buttons, the music source and the sound are that one's.
            Journal.add("a newer screen has the buttons: left to it")
            if (!MediaHub.lastPlaying) PlaybackService.stop(this)
        }
        cast.release()
        Journal.flush(this)
        root.removeAllViews()
        web.destroy()
        super.onDestroy()
    }
}

/**
 * The system pauses a page's video the moment its window is hidden, and pauses it again if it is
 * restarted. On the car screen the page is therefore never told that its window was hidden: the
 * picture is not drawn anywhere, the sound goes on.
 */
class CarWebView(context: Context) : WebView(context) {
    var keepVisible = false

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(if (keepVisible) View.VISIBLE else visibility)
    }
}
