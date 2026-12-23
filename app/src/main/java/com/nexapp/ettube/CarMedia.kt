package com.nexapp.ettube

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaDescription
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.media.MediaBrowserService
import android.view.KeyEvent
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * The one media session of the app. The buttons of the steering wheel, of a headset and of the
 * notification all arrive here, and are handed to whoever is playing: the screen (MainActivity) or
 * the player without a screen (DrivePlayer). The car's own music card shows what is told here.
 */
object MediaHub {

    @Volatile
    private var session: MediaSession? = null

    @Volatile
    private var app: Context? = null

    private val main = Handler(Looper.getMainLooper())

    /** Who is playing now. Only it may change what the car shows. */
    @Volatile
    var owner: Any? = null
        private set

    @Volatile
    private var onCommand: ((String) -> Unit)? = null

    @Volatile
    private var lastPlaying = false

    private const val ACTIONS = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
        PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or
        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
        PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND or
        PlaybackState.ACTION_PLAY_FROM_MEDIA_ID or PlaybackState.ACTION_PLAY_FROM_SEARCH or
        PlaybackState.ACTION_SEEK_TO

    /** A new player takes the commands: play, pause, next, prev. The one before it is paused. */
    fun take(who: Any, commands: (String) -> Unit) {
        val before = owner
        val old = onCommand
        owner = who
        onCommand = commands
        if (before != null && before !== who) {
            Journal.add("media: another player takes over")
            try {
                old?.invoke("pause")
            } catch (e: Exception) {
            }
        }
    }

    fun drop(who: Any) {
        if (owner === who) {
            owner = null
            onCommand = null
        }
    }

    private fun send(cmd: String) {
        val target = onCommand
        if (target != null) {
            target(cmd)
            return
        }
        // Nothing is open: in the car, "play" starts the last music again (the steering wheel, the
        // car's own play button). Anywhere else a stray button press starts nothing.
        val c = app
        if (c != null && cmd == "play" && CarMode.connected(c) == CarMode.PROJECTION) {
            Journal.add("media key play: nothing open, the last music starts")
            CarMusic.play(c, "resume")
        } else {
            Journal.add("media key $cmd: nothing is open")
        }
    }

    /** What the car shows: playing or paused, and where in the song. */
    fun state(
        who: Any,
        playing: Boolean,
        positionMs: Long = PlaybackState.PLAYBACK_POSITION_UNKNOWN,
        loading: Boolean = false
    ) {
        if (owner != null && owner !== who) return
        lastPlaying = playing
        try {
            session?.setPlaybackState(
                PlaybackState.Builder()
                    .setActions(ACTIONS)
                    .setState(
                        if (loading) PlaybackState.STATE_BUFFERING
                        else if (playing) PlaybackState.STATE_PLAYING
                        else PlaybackState.STATE_PAUSED,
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
    private var art: Bitmap? = null

    /** The song the page says it is playing (name, artist, picture, length), as the page sends it. */
    fun meta(who: Any, json: String) {
        if (owner != null && owner !== who) return
        try {
            val o = JSONObject(json)
            main.post {
                if (owner != null && owner !== who) return@post
                show(o.optString("t"), o.optString("a"), o.optString("p"), o.optLong("d"))
                if (o.optBoolean("playing") == lastPlaying) state(who, lastPlaying, o.optLong("pos"))
            }
        } catch (e: Exception) {
        }
    }

    /** Nothing in particular is playing any more: the card goes back to the app's name. */
    fun clear(who: Any) {
        if (owner != null && owner !== who) return
        main.post { show("", "", "", 0) }
    }

    private fun show(newTitle: String, newArtist: String, picture: String, newDuration: Long) {
        val key = "$newTitle|$newArtist|$picture|$newDuration"
        if (key == shown) return
        shown = key
        title = newTitle
        artist = newArtist
        durationMs = newDuration
        if (picture != artUrl) {
            art = null
            artUrl = picture
            if (picture.startsWith("https://")) fetchArt(picture)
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

    private fun fetchArt(url: String) {
        thread {
            try {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 8000
                }
                val full = conn.inputStream.use { BitmapFactory.decodeStream(it) }
                conn.disconnect()
                if (full != null) {
                    // Small enough to be handed to the car without trouble.
                    val side = maxOf(full.width, full.height)
                    val small = if (side > 400)
                        Bitmap.createScaledBitmap(full, full.width * 400 / side, full.height * 400 / side, true)
                    else full
                    main.post {
                        if (artUrl == url) {
                            art = small
                            put()
                        }
                    }
                }
            } catch (e: Exception) {
            }
        }
    }

    @Synchronized
    fun get(context: Context): MediaSession? {
        app = context.applicationContext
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
                    override fun onSeekTo(pos: Long) = send("seek:$pos")

                    /** A row of the car's own list was chosen. */
                    override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) {
                        app?.let { CarMusic.play(it, mediaId ?: "resume") }
                    }

                    /** "Play music on E.T Tube", said to the car: the last music goes on. */
                    override fun onPlayFromSearch(query: String?, extras: Bundle?) {
                        app?.let { CarMusic.play(it, "resume") }
                    }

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
 * The music the car's own list offers. While the car moves Android Auto shows no screen of any app,
 * only its own music screen: a short list, the name of the song, play and pause. These are the rows
 * of that list, and what each of them plays.
 */
object CarMusic {

    private const val MIX = "https://music.youtube.com/watch?list=RDTMAK5uy_kset8DisdE7LSD4TNjEVvrKRTmG7a56sY"
    private const val LIKED = "https://music.youtube.com/watch?list=LM"

    fun items(context: Context): MutableList<MediaBrowser.MediaItem> {
        val list = ArrayList<MediaBrowser.MediaItem>()
        fun row(id: String, title: String, sub: String) = list.add(
            MediaBrowser.MediaItem(
                MediaDescription.Builder().setMediaId(id).setTitle(title).setSubtitle(sub).build(),
                MediaBrowser.MediaItem.FLAG_PLAYABLE
            )
        )
        // "Carry on where you stopped" / "The last music"
        if (last(context) != null) row(
            "resume",
            "\u05d4\u05de\u05e9\u05da \u05de\u05d0\u05d9\u05e4\u05d4 \u05e9\u05e2\u05e6\u05e8\u05ea",
            "\u05d4\u05de\u05d5\u05d6\u05d9\u05e7\u05d4 \u05d4\u05d0\u05d7\u05e8\u05d5\u05e0\u05d4"
        )
        // "My mix"
        row("mix", "\u05d4\u05de\u05d9\u05e7\u05e1 \u05e9\u05dc\u05d9", "YouTube Music")
        // "Songs I liked"
        row("liked", "\u05e9\u05d9\u05e8\u05d9\u05dd \u05e9\u05d0\u05d4\u05d1\u05ea\u05d9", "YouTube Music")
        // "Full screen: YouTube and channels" / "Only when the car is parked"
        row(
            "screen",
            "\u05de\u05e1\u05da \u05de\u05dc\u05d0: YouTube \u05d5\u05e2\u05e8\u05d5\u05e6\u05d9\u05dd",
            "\u05e8\u05e7 \u05db\u05e9\u05d4\u05e8\u05db\u05d1 \u05d7\u05d5\u05e0\u05d4"
        )
        return list
    }

    fun play(context: Context, id: String) {
        val app = context.applicationContext
        when (id) {
            "screen" -> {
                Journal.add("car list: the full screen is asked for")
                CarMode.wantScreen(app)
            }
            "mix" -> {
                Journal.add("car list: mix")
                DrivePlayer.play(app, MIX)
            }
            "liked" -> {
                Journal.add("car list: liked")
                DrivePlayer.play(app, LIKED)
            }
            else -> {
                Journal.add("car list: carry on")
                DrivePlayer.play(app, last(app) ?: MIX)
            }
        }
    }

    /** The last song of YouTube Music that was open, with its list: where "carry on" starts. */
    fun last(context: Context): String? = try {
        context.getSharedPreferences("app", Context.MODE_PRIVATE).getString("last_music", null)
            ?.takeIf { it.startsWith("https://music.youtube.com/") || it.startsWith("https://et-tube.pages.dev/") }
    } catch (e: Exception) {
        null
    }

    fun remember(context: Context, url: String, test: Boolean = false) {
        if (!url.startsWith("https://music.youtube.com/watch") && !test) return
        try {
            context.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putString("last_music", url).apply()
        } catch (e: Exception) {
        }
    }
}

/**
 * One icon, two jobs. Android Auto shows an app either as a "parked" app (its own full screen, only
 * while the car stands still: the icon is grey while it moves) or as a music source (its icon opens
 * Android Auto's own music screen, also while driving). It cannot be both at the same moment, and it
 * does not tell an app whether the car moves. So the app switches itself:
 *   - the car moves (the phone's own movement sensing says so): music source, the icon opens music;
 *   - the car stands: parked app, the icon opens the full screen as always;
 *   - while the full screen is on the car display it is a music source too, so the steering wheel
 *     buttons come to it (the screen is already open, the icon does not matter then).
 */
object CarMode {

    const val PROJECTION = 2
    private const val HALF_DAY = 12 * 60 * 60 * 1000L

    /** True while the app's own screen is on the car display. */
    @Volatile
    var onCarScreen = false

    private val main = Handler(Looper.getMainLooper())

    private fun prefs(context: Context) = context.getSharedPreferences("car", Context.MODE_PRIVATE)

    fun driving(context: Context): Boolean = try {
        val p = prefs(context)
        p.getBoolean("driving", false) && System.currentTimeMillis() - p.getLong("driving_at", 0L) < HALF_DAY
    } catch (e: Exception) {
        false
    }

    fun setDriving(context: Context, on: Boolean, why: String) {
        val app = context.applicationContext
        try {
            val p = prefs(app)
            val was = p.getBoolean("driving", false)
            p.edit().putBoolean("driving", on).putLong("driving_at", System.currentTimeMillis()).apply()
            if (was != on) Journal.add("drive: ${if (on) "moving" else "standing"} ($why)")
        } catch (e: Exception) {
        }
        apply(app)
    }

    /**
     * The row "full screen" of the car's list: for a minute and a half the icon opens the full screen
     * again. If the car really stands, the screen opens and the app knows it stands. If it moves,
     * Android Auto refuses, and the icon goes back to music by itself.
     */
    fun wantScreen(context: Context) {
        val app = context.applicationContext
        try {
            prefs(app).edit().putLong("screen_until", System.currentTimeMillis() + 90_000L).apply()
        } catch (e: Exception) {
        }
        apply(app)
        main.postDelayed({ apply(app) }, 92_000L)
        // The same again from the system's clock, in case the app is put to sleep in between.
        try {
            val alarm = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val back = PendingIntent.getBroadcast(
                app, 3, Intent(app, ModeReceiver::class.java).setAction(ModeReceiver.APPLY),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            alarm.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 95_000L, back)
        } catch (e: Exception) {
        }
    }

    /** Sets what the icon is right now, from what is known. */
    fun apply(context: Context) {
        val app = context.applicationContext
        try {
            val waitingForScreen = System.currentTimeMillis() < prefs(app).getLong("screen_until", 0L)
            val on = onCarScreen || (driving(app) && !waitingForScreen)
            val service = ComponentName(app, CarMediaService::class.java)
            val want = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            val pm = app.packageManager
            val now = pm.getComponentEnabledSetting(service)
            // "Default" is what the manifest says: off.
            val isOn = now == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            if (isOn == on) return
            pm.setComponentEnabledSetting(service, want, PackageManager.DONT_KILL_APP)
            Journal.add("car music source ${if (on) "on" else "off"}")
        } catch (e: Exception) {
            Journal.add("car music source failed ${e.javaClass.simpleName}")
        }
    }

    /** Is the phone connected to a car screen right now? 2 = Android Auto, 0 = no, null = not known. */
    fun connected(context: Context): Int? = try {
        context.contentResolver.query(
            Uri.parse("content://androidx.car.app.connection"),
            arrayOf("CarConnectionState"), null, null, null
        )?.use { c ->
            val column = c.getColumnIndex("CarConnectionState")
            if (column >= 0 && c.moveToNext()) c.getInt(column) else null
        }
    } catch (e: Exception) {
        null
    }
}

/** Wakes the app for a moment to set the icon again (after the "full screen" minute and a half). */
class ModeReceiver : BroadcastReceiver() {

    companion object {
        const val APPLY = "com.nexapp.ettube.APPLY_MODE"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == APPLY) CarMode.apply(context)
    }
}

/**
 * Makes the app a music source in the eyes of Android Auto: the steering wheel buttons come to it,
 * and its icon opens the car's own music screen with the short list of CarMusic.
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
        Journal.add("car list asked")
        result.sendResult(if (parentId == "root") CarMusic.items(this) else mutableListOf())
    }

    override fun onDestroy() {
        Journal.add("car media service off")
        Journal.flush(this)
        super.onDestroy()
    }
}
