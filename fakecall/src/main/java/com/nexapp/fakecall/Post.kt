package com.nexapp.fakecall

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Posts what a calling app posts. do = new | old | talk | message | end */
class Post : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val m = c.getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel("c", "calls", NotificationManager.IMPORTANCE_HIGH))
        val p = PendingIntent.getBroadcast(c, 0, Intent(c, Post::class.java), PendingIntent.FLAG_IMMUTABLE)
        val who = Person.Builder().setName("AppCaller").build()
        val b = Notification.Builder(c, "c").setSmallIcon(android.R.drawable.sym_call_incoming).setContentTitle("AppCaller")
        when (i.getStringExtra("do")) {
            "new" -> b.setCategory(Notification.CATEGORY_CALL).setFullScreenIntent(p, true)
                .setStyle(Notification.CallStyle.forIncomingCall(who, p, p))
            "old" -> b.setCategory(Notification.CATEGORY_CALL).setFullScreenIntent(p, true)
                .addAction(Notification.Action.Builder(null, "Decline", p).build())
                .addAction(Notification.Action.Builder(null, "Answer", p).build())
            "talk" -> b.setCategory(Notification.CATEGORY_CALL).setUsesChronometer(true)
                .addAction(Notification.Action.Builder(null, "Hang up", p).build())
            "message" -> b.setCategory(Notification.CATEGORY_MESSAGE).setContentTitle("SecretMessage")
            else -> { m.cancelAll(); return }
        }
        m.notify(if (i.getStringExtra("do") == "message") 2 else 1, b.build())
    }
}
