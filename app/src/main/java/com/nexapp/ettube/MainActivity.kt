package com.nexapp.ettube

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
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * One screen: YouTube's own mobile site in a WebView.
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

    private val home = "https://m.youtube.com/"

    /*
     * A car screen is far wider than a video. Left alone, the site draws the player taller than the
     * screen (the bottom of the picture and the controls fall off it), and its full-screen mode leaves
     * black bands on both sides.
     *   - On the page: the player is never taller than the screen, the whole picture stays visible.
     *   - In full screen: the picture covers the whole screen, edge to edge.
     * 48px is the height of the site's top bar. Checked on the live site at 1200x480.
     */
    private val wideScreenCss = """
        @media (min-aspect-ratio: 3/2) {
          html:not(:fullscreen) #player-container-id,
          html:not(:fullscreen) #player-container-id #player,
          html:not(:fullscreen) #player-container-id #movie_player {
            height: calc(100vh - 48px) !important; padding-bottom: 0 !important; }
          #player-container-id video.html5-main-video {
            height: calc(100vh - 48px) !important; object-fit: contain !important; top: 0 !important; }
        }
        :fullscreen #movie_player video.html5-main-video,
        #player-container-id:fullscreen video.html5-main-video {
          position: fixed !important; left: 0 !important; top: 0 !important;
          width: 100vw !important; height: 100vh !important; object-fit: cover !important; }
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
              say('js video ' + n + ' t=' + Math.round(v.currentTime) + ' real=' + realState());
            }, true);
          });
          setInterval(function(){
            var v = document.querySelector('video'); if (!v) return;
            say('js tick t=' + Math.round(v.currentTime) + ' paused=' + v.paused + ' real=' + realState());
          }, 10000);
        })();
    """.trimIndent()

    private lateinit var root: FrameLayout
    private lateinit var web: WebView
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

    private val flushJournal = object : Runnable {
        override fun run() {
            Journal.flush(this@MainActivity)
            handler.postDelayed(this, 8000)
        }
    }

    /** Closes the black phone screen once the app has really left the car screen. */
    private val closeDim = Runnable {
        Journal.add("closing dim: app left the screen")
        DimActivity.current?.finish()
    }

    private val openDim = Runnable { showDimOnPhone() }

    private val screenEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Journal.add("broadcast ${intent.action?.substringAfterLast('.')} ${state()}")
            if (intent.action == Intent.ACTION_SCREEN_OFF) wakePhoneAgain()
        }
    }

    private class Bridge {
        @JavascriptInterface
        fun ev(text: String) {
            Journal.add(if (text.length > 120) text.substring(0, 120) else text)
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

        root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        web = WebView(this)
        root.addView(
            web,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(root)

        // Android 15 draws apps under the system bars. Keep the page clear of them and of the keyboard.
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(
                    WindowInsets.Type.systemBars() or
                        WindowInsets.Type.displayCutout() or
                        WindowInsets.Type.ime()
                )
                v.setPadding(i.left, i.top, i.right, i.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(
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
                return scheme != "http" && scheme != "https"
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                // Older WebViews cannot run a script before the page: this is the next best moment.
                if (!scriptAtStart) web.evaluateJavascript(pageScript, null)
            }

            override fun onPageCommitVisible(view: WebView, url: String) {
                applyWideScreenCss()
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (!scriptAtStart) web.evaluateJavascript(pageScript, null)
                applyWideScreenCss()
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
            asked.startsWith("https://et-tube.pages.dev/") ||
            asked.startsWith("https://accounts.google.com/")
        return if (allowed) asked else home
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
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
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
        onCarSession = displayId() != Display.DEFAULT_DISPLAY
        handler.removeCallbacks(closeDim)
        // Six hours at most, so a forgotten session can never drain the battery for days.
        try {
            wakeLock?.acquire(6 * 60 * 60 * 1000L)
        } catch (e: Exception) {
        }
        if (webPaused) {
            web.onResume()
            webPaused = false
        }
    }

    override fun onResume() {
        super.onResume()
        Journal.add("onResume ${state()}")
        // On the car screen the app stays in front of the phone's lock screen; on the phone it does not.
        if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(displayId() != Display.DEFAULT_DISPLAY)
        handler.removeCallbacks(openDim)
        handler.postDelayed(openDim, 1500)
        // Updates are offered on the phone only, never on the car screen.
        if (displayId() == Display.DEFAULT_DISPLAY) {
            Updater.check(this, intent?.getStringExtra("ettube_update_info"))
            intent?.removeExtra("ettube_update_info")
        }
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
        if (phoneScreenOn || onPhone) {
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
            try {
                if (wakeLock?.isHeld == true) wakeLock?.release()
            } catch (e: Exception) {
            }
            handler.postDelayed(closeDim, 3000)
        }
        // On the car screen, stopped because the phone's screen went off: playback is left alone.
        CookieManager.getInstance().flush()
        Journal.flush(this)
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        Journal.add("focus=$hasFocus")
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        Journal.add(
            "config ${newConfig.screenWidthDp}x${newConfig.screenHeightDp}dp " +
                "orientation=${newConfig.orientation} ${state()}"
        )
    }

    override fun onDestroy() {
        Journal.add("onDestroy finishing=$isFinishing")
        handler.removeCallbacksAndMessages(null)
        try {
            unregisterReceiver(screenEvents)
        } catch (e: Exception) {
        }
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (e: Exception) {
        }
        DimActivity.current?.finish()
        Journal.flush(this)
        root.removeAllViews()
        web.destroy()
        super.onDestroy()
    }
}
