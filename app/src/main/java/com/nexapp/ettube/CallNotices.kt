package com.nexapp.ettube

import android.app.Notification
import android.app.Person
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Calls of WhatsApp and the like. Android tells other apps about them only through their notification,
 * so the owner is asked to let this app read notifications.
 *
 * Everything that is not a call is dropped on the first line, unread. What a call says (who, and in
 * which app) is only handed to the banner on the screen: never in the journal, never sent, never saved.
 */
class CallNotices : NotificationListenerService() {

    companion object {
        /** The banner of the screen that is open now. Null: nobody is interested. */
        @Volatile
        var listener: CallBanner? = null

        /** Ordinary phone calls: the banner already hears of those directly. */
        private val phoneApps = setOf(
            "com.android.server.telecom", "com.android.dialer", "com.google.android.dialer",
            "com.samsung.android.dialer", "com.samsung.android.incallui", "com.android.incallui",
            "com.android.phone"
        )
        private val names = mapOf(
            "com.whatsapp" to "WhatsApp", "com.whatsapp.w4b" to "WhatsApp Business",
            "org.telegram.messenger" to "Telegram", "com.facebook.orca" to "Messenger",
            "org.thoughtcrime.securesms" to "Signal", "com.viber.voip" to "Viber",
            "com.google.android.apps.tachyon" to "Google Meet", "com.skype.raider" to "Skype",
            "com.microsoft.teams" to "Teams", "us.zoom.videomeetings" to "Zoom",
            "com.instagram.android" to "Instagram"
        )
    }

    private val handler = Handler(Looper.getMainLooper())
    private val calls = HashSet<String>()
    private var lastRing = 0L

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val n = sbn.notification ?: return
        if (n.category != Notification.CATEGORY_CALL || sbn.packageName in phoneApps ||
            sbn.packageName == packageName) return
        val type = n.extras.getInt("android.callType", 0)
        val incoming = when (type) {
            1 -> true
            2, 3 -> false
            // Older kind of notification: one that rings takes the whole screen and can be answered or refused.
            else -> n.fullScreenIntent != null && (n.actions?.size ?: 0) >= 2
        }
        val now = SystemClock.elapsedRealtime()
        val key = sbn.key
        if (incoming) {
            lastRing = now
            val person = if (Build.VERSION.SDK_INT >= 31) try {
                @Suppress("DEPRECATION")
                n.extras.getParcelable<Person>("android.callPerson")?.name
            } catch (e: Exception) {
                null
            } else null
            val who = (person ?: n.extras.getCharSequence(Notification.EXTRA_TITLE))?.toString().orEmpty()
            val app = names[sbn.packageName] ?: try {
                packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
            } catch (e: Exception) {
                ""
            }
            handler.post { calls.add(key); listener?.appRings(key, who, app) }
        } else handler.post {
            // Answered, or a call made by the owner. A notice that merely calls itself a call is ignored.
            if (key in calls || type == 2 || now - lastRing < 10000) {
                calls.add(key)
                listener?.appTalks(key)
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        val key = sbn.key
        handler.post { if (calls.remove(key)) listener?.appEnded(key) }
    }

    override fun onListenerConnected() {
        Journal.add("call: hearing of app calls")
    }

    override fun onListenerDisconnected() {
        handler.post { calls.toList().forEach { listener?.appEnded(it) }; calls.clear() }
    }
}
