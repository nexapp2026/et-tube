package com.nexapp.ettube

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.session.MediaSession
import android.os.Build
import android.os.IBinder

/**
 * Keeps the sound alive while the app is not on the car screen (the navigation is shown instead).
 * Android only lets an app go on playing in the background when it holds a notification like this
 * one. No picture is ever shown from here: sound only.
 */
class PlaybackService : Service() {

    companion object {
        @Volatile
        var running = false

        /** The media session of the screen that is playing: puts play and pause on the notification. */
        @Volatile
        var token: MediaSession.Token? = null

        fun start(context: Context) {
            if (running) return
            try {
                context.startForegroundService(Intent(context, PlaybackService::class.java))
            } catch (e: Exception) {
                Journal.add("sound service not started ${e.javaClass.simpleName}")
            }
        }

        fun stop(context: Context) {
            // Music asked from the car's list plays without a screen: the screen closing must not end it.
            if (DrivePlayer.active) return
            if (!running) return
            running = false
            try {
                context.stopService(Intent(context, PlaybackService::class.java))
            } catch (e: Exception) {
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(
                NotificationChannel("playback", "E.T Tube", NotificationManager.IMPORTANCE_LOW)
            )
            val open = PendingIntent.getActivity(
                this, 1,
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val builder = Notification.Builder(this, "playback")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle("E.T Tube")
                .setContentText("\u05de\u05e0\u05d2\u05df \u05d1\u05e8\u05e7\u05e2")
                .setContentIntent(open)
                .setOngoing(true)
            token?.let { builder.setStyle(Notification.MediaStyle().setMediaSession(it)) }
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(7, builder.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(7, builder.build())
            }
            running = true
            Journal.add("sound service on")
        } catch (e: Exception) {
            Journal.add("sound service failed ${e.javaClass.simpleName}")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        Journal.add("sound service off")
        super.onDestroy()
    }
}
