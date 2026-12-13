package com.nexapp.ettube

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature

/**
 * One screen: YouTube's own mobile site in a WebView.
 *
 * The app exists to be shown on the car screen by Android Auto while the car is parked. Android Auto
 * closes parked apps by itself when the car moves; onStop below also pauses the video, so nothing
 * keeps playing behind.
 */
class MainActivity : Activity() {

    private val home = "https://m.youtube.com/"

    private lateinit var root: FrameLayout
    private lateinit var web: WebView

    // The view YouTube hands over when its own full-screen button is pressed.
    private var fullView: View? = null
    private var fullCallback: WebChromeClient.CustomViewCallback? = null

    /*
     * The phone's screen is normally off while the car shows the app. A partial wake lock keeps the
     * processor and the network running for as long as the app is on a screen, and is let go the
     * moment it leaves one.
     */
    private var wakeLock: PowerManager.WakeLock? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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

        try {
            val power = getSystemService(POWER_SERVICE) as PowerManager
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ettube:playback").apply {
                setReferenceCounted(false)
            }
        } catch (e: Exception) {
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                // Web pages stay here. Anything else (intent://, market://, vnd.youtube:) would try
                // to leave for another app on the phone, which is not what a car screen wants.
                val scheme = request.url.scheme ?: ""
                return scheme != "http" && scheme != "https"
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (fullView != null) {
                    callback.onCustomViewHidden()
                    return
                }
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

        if (savedInstanceState == null) {
            web.loadUrl(home)
        } else {
            web.restoreState(savedInstanceState)
        }
    }

    private fun leaveFullScreen() {
        val view = fullView ?: return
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

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onStart() {
        super.onStart()
        // Six hours at most, so a forgotten session can never drain the battery for days.
        try {
            wakeLock?.acquire(6 * 60 * 60 * 1000L)
        } catch (e: Exception) {
        }
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
    }

    override fun onStop() {
        // Leaving the screen (the car started moving, or another app was opened) stops the video.
        web.evaluateJavascript(
            "document.querySelectorAll('video').forEach(function(v){try{v.pause()}catch(e){}})",
            null
        )
        web.onPause()
        CookieManager.getInstance().flush()
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (e: Exception) {
        }
        super.onStop()
    }

    override fun onDestroy() {
        root.removeAllViews()
        web.destroy()
        super.onDestroy()
    }
}
