package com.nexapp.ettube

import android.annotation.SuppressLint
import android.app.Presentation
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioManager
import android.media.ImageReader
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Music without a screen. While the car moves Android Auto shows no screen of the app, so the page
 * of YouTube Music is opened here where nobody sees it, and only its sound comes out. The car's own
 * music screen (the list, the name of the song, play, pause, next) drives it through MediaHub.
 *
 * The page lives in a window on a small screen that exists in memory only: a page that is in no
 * window at all is treated as hidden, and a hidden page gets its video paused.
 */
@SuppressLint("StaticFieldLeak")
object DrivePlayer {

    private const val W = 412
    private const val H = 732

    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var web: CarWebView? = null
    private var screen: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var window: Presentation? = null
    private var drain: HandlerThread? = null
    private var lock: PowerManager.WakeLock? = null
    private var events: BroadcastReceiver? = null
    private var ticks = 0

    /** True from the moment music is asked for here until it is let go completely. */
    @Volatile
    var active = false
        private set

    private var playing = false
    private var userPaused = false

    /** Paused for ten minutes: everything is let go. */
    private val idle = Runnable { if (active && !playing) stop("paused for long") }

    private val flush = object : Runnable {
        override fun run() {
            app?.let { Journal.flush(it) }
            if (active) main.postDelayed(this, 60_000L)
        }
    }

    /** A while after a page was asked for: is it playing? If it waits for a push, it gets one. */
    private val nudge = Runnable {
        val w = web ?: return@Runnable
        if (!active || userPaused) return@Runnable
        w.evaluateJavascript(
            "(function(){var v=document.querySelector('video');" +
                "if(v&&v.paused&&!v.ended){try{v.play()}catch(e){}}" +
                "return location.hostname+location.pathname+' '+(v?((v.paused?'paused':'playing')+' ready='+v.readyState):'no video')})()"
        ) { answer -> Journal.add("drive player: $answer") }
    }

    fun play(context: Context, url: String) {
        val c = context.applicationContext
        main.post { start(c, url) }
    }

    private fun start(c: Context, url: String) {
        try {
            app = c
            Journal.add("drive player: play ${Uri.parse(url).host}")
            active = true
            userPaused = false
            playing = false
            MediaHub.take(this) { cmd -> command(cmd) }
            MediaHub.state(this, false, 0L, loading = true)
            PlaybackService.token = MediaHub.get(c)?.sessionToken
            PlaybackService.start(c)
            hold(c)
            watch(c)
            val w = web ?: build(c)
            w.loadUrl(url)
            main.removeCallbacks(idle)
            main.removeCallbacks(nudge)
            main.postDelayed(nudge, 6000L)
            main.postDelayed(nudge, 14000L)
            main.removeCallbacks(flush)
            main.postDelayed(flush, 8000L)
        } catch (e: Exception) {
            Journal.add("drive player failed ${e.javaClass.simpleName} ${e.message?.take(80)}")
        }
    }

    private fun command(cmd: String) {
        Journal.add("media key $cmd (no screen)")
        if (cmd == "pause") userPaused = true else if (cmd == "play") userPaused = false
        val w = web
        if (w == null) {
            val c = app
            if (cmd == "play" && c != null) CarMusic.play(c, "resume")
            return
        }
        w.evaluateJavascript("window.__etMedia&&window.__etMedia('$cmd')", null)
    }

    private fun playingNow(p: Boolean) {
        if (!active) return
        playing = p
        main.removeCallbacks(idle)
        if (p) userPaused = false else main.postDelayed(idle, 10 * 60 * 1000L)
        MediaHub.state(this, p)
    }

    private class Bridge {
        @JavascriptInterface
        fun last(): String = ""

        @JavascriptInterface
        fun ev(text: String) {
            if (text.startsWith("js video play")) main.post { playingNow(!text.endsWith(" silent")) }
            else if (text.startsWith("js video pause") || text.startsWith("js video ended")) main.post { playingNow(false) }
            // One tick in three: enough to see from a desk that the song moves on.
            if (text.startsWith("js tick") && ticks++ % 3 != 0) return
            Journal.add("drive " + if (text.length > 110) text.substring(0, 110) else text)
        }

        @JavascriptInterface
        fun meta(json: String) {
            MediaHub.meta(DrivePlayer, json)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun build(c: Context): CarWebView {
        val w = CarWebView(c)
        w.keepVisible = true
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            loadWithOverviewMode = true
            useWideViewPort = true
            // The same browser the screen of the app says it is (see MainActivity).
            userAgentString = userAgentString
                .replace("; wv", "")
                .replace(Regex(" Build/[^;)]+"), "")
                .replace(" Version/4.0", "")
        }
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                WebSettingsCompat.setRequestedWithHeaderOriginAllowList(w.settings, emptySet())
            }
        } catch (e: Exception) {
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        w.addJavascriptInterface(Bridge(), "ETJ")
        var atStart = false
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                WebViewCompat.addDocumentStartJavaScript(w, PageCode.script, setOf("*"))
                atStart = true
            }
        } catch (e: Exception) {
        }
        val scriptAtStart = atStart
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val scheme = request.url.scheme ?: ""
                return scheme != "http" && scheme != "https"
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val host = request.url.host ?: return null
                if (PageCode.adHosts.any { host == it || host.endsWith(".$it") }) {
                    return WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
                }
                return null
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                CarMusic.remember(c, url)
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                if (!scriptAtStart) view.evaluateJavascript(PageCode.script, null)
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (!scriptAtStart) view.evaluateJavascript(PageCode.script, null)
                // The site's name only, never the page.
                Journal.add("drive player: page finished ${Uri.parse(url).host}")
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: android.webkit.WebResourceError
            ) {
                if (request.isForMainFrame) Journal.add("drive player: page failed code=${error.errorCode}")
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        }
        // The window nobody sees. Its pictures are thrown away as they come.
        try {
            val manager = c.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val thread = HandlerThread("ettube-drain").apply { start() }
            val r = ImageReader.newInstance(W, H, PixelFormat.RGBA_8888, 2)
            r.setOnImageAvailableListener({ source ->
                try {
                    source.acquireLatestImage()?.close()
                } catch (e: Exception) {
                }
            }, Handler(thread.looper))
            val d = manager.createVirtualDisplay(
                "ETTubeMusic", W, H, 160, r.surface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
            )
            drain = thread
            reader = r
            screen = d
            val p = Presentation(c, d.display)
            p.setContentView(w)
            p.show()
            window = p
            Journal.add("drive player: hidden screen ${d.display.displayId}")
        } catch (e: Exception) {
            Journal.add("drive player: no hidden screen (${e.javaClass.simpleName} ${e.message?.take(60)}), playing without one")
        }
        web = w
        return w
    }

    /** The processor and the network stay awake while music plays with the phone's screen off. */
    private fun hold(c: Context) {
        try {
            if (lock == null) {
                val power = c.getSystemService(Context.POWER_SERVICE) as PowerManager
                lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ettube:drive").apply {
                    setReferenceCounted(false)
                }
            }
            lock?.acquire(6 * 60 * 60 * 1000L)
        } catch (e: Exception) {
        }
    }

    /** The car is unplugged, or the sound would jump to the phone's own speaker: the music stops. */
    private fun watch(c: Context) {
        if (events != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                    Journal.add("drive player: the sound left the car")
                    if (playing) command("pause")
                } else if (CarMode.connected(c) == 0) {
                    stop("the car is gone")
                }
            }
        }
        try {
            val filter = IntentFilter().apply {
                addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
                addAction("androidx.car.app.connection.action.CAR_CONNECTION_UPDATED")
            }
            if (Build.VERSION.SDK_INT >= 33) c.registerReceiver(r, filter, Context.RECEIVER_EXPORTED)
            else c.registerReceiver(r, filter)
            events = r
        } catch (e: Exception) {
        }
    }

    fun stop(why: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { stop(why) }
            return
        }
        if (!active && web == null) return
        Journal.add("drive player: off ($why)")
        main.removeCallbacks(idle)
        main.removeCallbacks(nudge)
        main.removeCallbacks(flush)
        playing = false
        MediaHub.state(this, false)
        MediaHub.clear(this)
        MediaHub.drop(this)
        active = false
        val c = app
        try {
            events?.let { c?.unregisterReceiver(it) }
        } catch (e: Exception) {
        }
        events = null
        try {
            web?.stopLoading()
            web?.loadUrl("about:blank")
        } catch (e: Exception) {
        }
        try {
            window?.dismiss()
        } catch (e: Exception) {
        }
        window = null
        try {
            web?.destroy()
        } catch (e: Exception) {
        }
        web = null
        try {
            screen?.release()
        } catch (e: Exception) {
        }
        screen = null
        try {
            reader?.close()
        } catch (e: Exception) {
        }
        reader = null
        try {
            drain?.quitSafely()
        } catch (e: Exception) {
        }
        drain = null
        try {
            if (lock?.isHeld == true) lock?.release()
        } catch (e: Exception) {
        }
        if (c != null) {
            PlaybackService.stop(c)
            CookieManager.getInstance().flush()
            Journal.flush(c)
        }
    }
}
