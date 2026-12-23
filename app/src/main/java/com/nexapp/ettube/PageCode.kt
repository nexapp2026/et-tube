package com.nexapp.ettube

/**
 * What the app adds to every page it shows: no advertising on YouTube, a video that goes on when its
 * picture is hidden, the media buttons, the name of the song for the car. The screen (MainActivity)
 * and the player without a screen (DrivePlayer) both use it, so both behave the same.
 */
object PageCode {

    /** Advertising servers: nothing is ever loaded from them. */
    val adHosts = listOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com"
    )

    val script = """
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
              var v = document.querySelector('video.html5-main-video');
              var r = v && v.videoHeight && window.innerHeight ?
                (window.innerWidth / window.innerHeight) / (v.videoWidth / v.videoHeight) : 1;
              var natural = r > 1.5 || r < 0.67;
              if (d.classList.contains('ettube-natural') !== natural) d.classList.toggle('ettube-natural', natural);
            };
            mark(); setInterval(mark, 150);
            window.addEventListener('popstate', mark, true);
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
          /* Media buttons (steering wheel, headset): next and previous song or channel, play, pause. */
          window.__etMedia = function(cmd){
            try {
              if (typeof window.etLive === 'function') { window.etLive(cmd); return; }
              var v = document.querySelector('video');
              if (cmd.indexOf('seek:') === 0) { if (v) v.currentTime = parseInt(cmd.slice(5), 10) / 1000; return; }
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
          /* The song that is playing, for the car's own music screen: name, artist, picture, length.
             It goes to the phone's media session only, never to the journal. */
          if (location.hostname === 'music.youtube.com') {
            var lastMeta = '', metaSent = 0;
            setInterval(function(){
              try {
                var v = document.querySelector('video'); if (!v) return;
                if (document.querySelector('.ad-showing, .ad-interrupting')) return;
                var m = navigator.mediaSession && navigator.mediaSession.metadata, art = '';
                if (m && m.artwork && m.artwork.length) art = m.artwork[m.artwork.length - 1].src || '';
                var o = { t: m ? (m.title || '') : '', a: m ? (m.artist || '') : '', p: art,
                          d: isFinite(v.duration) ? Math.round(v.duration * 1000) : 0,
                          playing: !v.paused && !v.ended };
                var key = JSON.stringify(o);
                if (key === lastMeta && Date.now() - metaSent < 10000) return;
                lastMeta = key; metaSent = Date.now(); o.pos = Math.round(v.currentTime * 1000);
                if (window.ETJ && ETJ.meta) ETJ.meta(JSON.stringify(o));
              } catch(e){}
            }, 1000);
          }
          setInterval(function(){
            var v = document.querySelector('video'); if (!v) return;
            say('js tick t=' + Math.round(v.currentTime) + ' paused=' + v.paused + ' real=' + realState());
          }, 10000);
        })();
    """.trimIndent()
}
