package com.nexapp.ettube

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.media.MediaBrowserService
import android.view.KeyEvent
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * The one media session of the app. The buttons of the steering wheel, of a headset and of the
 * notification all arrive here, and are handed to the screen that is playing. What is told here
 * (the song's name, the artist, the picture, playing or paused) is what the car's own music card
 * and the phone's notification show.
 */
object MediaHub {

    @Volatile
    private var session: MediaSession? = null

    private val main = Handler(Looper.getMainLooper())

    /** Whether the screen that holds the buttons is playing. */
    @Volatile
    var lastPlaying = false
        private set

    private const val ACTIONS = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
        PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or
        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
        PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND

    /** Playing or paused, and where in the song when that is known. */
    fun state(playing: Boolean, positionMs: Long = PlaybackState.PLAYBACK_POSITION_UNKNOWN) {
        lastPlaying = playing
        try {
            session?.setPlaybackState(
                PlaybackState.Builder()
                    .setActions(ACTIONS)
                    .setState(
                        if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                        positionMs,
                        if (playing) 1f else 0f
                    )
                    .build()
            )
        } catch (e: Exception) {
        }
    }

    private var shown = ""
    private var title = ""
    private var artist = ""
    private var durationMs = 0L
    private var artUrl = ""
    private var artBack = ""
    private var art: Bitmap? = null

    /**
     * What the page says it is playing, as the page sends it: name, artist, picture, length.
     * Without it the car's music card showed the app's name on a grey square and nothing else
     * (Elie's photo, 23.12.2026). The words themselves never go to the journal.
     */
    fun meta(json: String) {
        try {
            val o = JSONObject(json)
            main.post {
                val length = o.optLong("d")
                show(o.optString("t").take(200), o.optString("a").take(200), o.optString("p"), length, o.optString("bg"))
                if (length > 0 && o.has("pos") && o.optBoolean("playing") == lastPlaying) {
                    state(lastPlaying, o.optLong("pos"))
                }
            }
        } catch (e: Exception) {
        }
    }

    /** Nothing in particular is playing any more: the card goes back to the app's name. */
    fun clear() {
        main.post { show("", "", "", 0, "") }
    }

    private fun show(newTitle: String, newArtist: String, picture: String, newDuration: Long, back: String) {
        val key = "$newTitle|$newArtist|$picture|$newDuration|$back"
        if (key == shown) return
        shown = key
        if (newTitle != title) Journal.add(if (newTitle.isEmpty()) "card: no title" else "card: a new title")
        title = newTitle
        artist = newArtist
        durationMs = newDuration
        if (picture != artUrl || back != artBack) {
            art = null
            artUrl = picture
            artBack = back
            if (picture.startsWith("https://")) fetchArt(picture, back)
        }
        put()
    }

    private fun put() {
        try {
            val b = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title.ifEmpty { "E.T Tube" })
            if (artist.isNotEmpty()) b.putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
            if (durationMs > 0) b.putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs)
            art?.let { b.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) }
            session?.setMetadata(b.build())
        } catch (e: Exception) {
        }
    }

    /**
     * A channel's logo, set in the middle of a square of the colour the site shows it on. Handed
     * over as it is, a wide logo would be cut by the car to its middle and blown up.
     */
    private fun onPlate(logo: Bitmap, back: String): Bitmap {
        val size = 400
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(
            try {
                Color.parseColor(back)
            } catch (e: Exception) {
                0xFFF7F5F0.toInt()
            }
        )
        val room = size * 0.72f
        val scale = minOf(room / logo.width, room / logo.height)
        val w = logo.width * scale
        val h = logo.height * scale
        canvas.drawBitmap(
            logo,
            null,
            RectF((size - w) / 2f, (size - h) / 2f, (size + w) / 2f, (size + h) / 2f),
            Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        )
        return out
    }

    private fun fetchArt(url: String, back: String) {
        thread {
            try {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 8000
                }
                val full = conn.inputStream.use { BitmapFactory.decodeStream(it) }
                conn.disconnect()
                if (full == null) {
                    Journal.add("card: picture not readable")
                } else {
                    // Small enough to be handed to the car without trouble.
                    val side = maxOf(full.width, full.height)
                    val small = if (back.isNotEmpty()) onPlate(full, back)
                    else if (side > 400)
                        Bitmap.createScaledBitmap(full, full.width * 400 / side, full.height * 400 / side, true)
                    else full
                    main.post {
                        if (artUrl == url && artBack == back) {
                            art = small
                            put()
                            Journal.add("card: picture in ${small.width}x${small.height}")
                        }
                    }
                }
            } catch (e: Throwable) {
                Journal.add("card: no picture ${e.javaClass.simpleName}")
            }
        }
    }

    /*
     * The open screens of the app, the one that came to the front last at the end: that one takes
     * the commands (play, pause, next, prev). For a moment there are two of them: when the app is
     * opened in the car while it is open on the phone, Android starts the new screen first and
     * closes the old one only afterwards. The old one used to switch the buttons off while closing,
     * the new screen's too, and the steering wheel did nothing any more (Elie's car, 24.12.2026).
     */
    private val screens = ArrayList<Pair<Any, (String) -> Unit>>()

    /** This screen is the one in front now: the commands go to it. */
    @Synchronized
    fun take(screen: Any, onCommand: (String) -> Unit) {
        screens.removeAll { it.first === screen }
        screens.add(Pair(screen, onCommand))
    }

    /** This screen is closing: only its own place is given up, never the one of another screen. */
    @Synchronized
    fun leave(screen: Any) {
        screens.removeAll { it.first === screen }
    }

    /** True for the screen the commands go to, false for one that was replaced by a newer one. */
    @Synchronized
    fun holds(screen: Any): Boolean = screens.lastOrNull()?.first === screen

    @Synchronized
    private fun target(): ((String) -> Unit)? = screens.lastOrNull()?.second

    private fun send(cmd: String) {
        val screen = target()
        if (screen == null) Journal.add("media key $cmd: no screen open") else screen(cmd)
    }

    @Synchronized
    fun get(context: Context): MediaSession? {
        session?.let { return it }
        return try {
            MediaSession(context.applicationContext, "ETTube").apply {
                setCallback(object : MediaSession.Callback() {
                    override fun onPlay() = send("play")
                    override fun onPause() = send("pause")
                    override fun onStop() = send("pause")
                    override fun onSkipToNext() = send("next")
                    override fun onSkipToPrevious() = send("prev")
                    override fun onFastForward() = send("next")
                    override fun onRewind() = send("prev")
                    override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                        val event = if (Build.VERSION.SDK_INT >= 33)
                            mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                        else @Suppress("DEPRECATION")
                            mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                        if (event?.action == KeyEvent.ACTION_DOWN) {
                            when (event.keyCode) {
                                KeyEvent.KEYCODE_MEDIA_NEXT,
                                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                                KeyEvent.KEYCODE_CHANNEL_UP -> { send("next"); return true }
                                KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                                KeyEvent.KEYCODE_MEDIA_REWIND,
                                KeyEvent.KEYCODE_CHANNEL_DOWN -> { send("prev"); return true }
                            }
                            Journal.add("media button keyCode=${event.keyCode}")
                        }
                        return super.onMediaButtonEvent(mediaButtonIntent)
                    }
                }, Handler(Looper.getMainLooper()))
                setMetadata(
                    MediaMetadata.Builder()
                        .putString(MediaMetadata.METADATA_KEY_TITLE, "E.T Tube")
                        .build()
                )
                isActive = true
                session = this
            }
        } catch (e: Exception) {
            Journal.add("media session failed ${e.javaClass.simpleName}")
            null
        }
    }
}

/**
 * Makes the app a music source in the eyes of Android Auto. The car sends the steering wheel buttons
 * to the music source that is playing: without this they went to another music app (Spotify) even
 * while E.T Tube was the one playing. There is no list to browse here: buttons only.
 */
class CarMediaService : MediaBrowserService() {

    override fun onCreate() {
        super.onCreate()
        try {
            MediaHub.get(this)?.let { sessionToken = it.sessionToken }
            Journal.add("car media service on")
        } catch (e: Exception) {
            Journal.add("car media service failed ${e.javaClass.simpleName}")
        }
    }

    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?): BrowserRoot =
        BrowserRoot("root", null)

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaBrowser.MediaItem>>) {
        result.sendResult(mutableListOf())
    }
}
