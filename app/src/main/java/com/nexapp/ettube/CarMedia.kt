package com.nexapp.ettube

import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaSession
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.media.MediaBrowserService
import android.view.KeyEvent

/**
 * The one media session of the app. The buttons of the steering wheel, of a headset and of the
 * notification all arrive here, and are handed to the screen that is playing.
 */
object MediaHub {

    @Volatile
    private var session: MediaSession? = null

    /** The screen that is playing takes the commands: play, pause, next, prev. */
    @Volatile
    var onCommand: ((String) -> Unit)? = null

    private fun send(cmd: String) {
        val target = onCommand
        if (target == null) Journal.add("media key $cmd: no screen open") else target(cmd)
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
