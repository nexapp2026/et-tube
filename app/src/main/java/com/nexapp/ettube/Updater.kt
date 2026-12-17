package com.nexapp.ettube

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Updates the app from its own site, without going back to the browser.
 *
 * Every time the app comes on the phone's screen (never on the car screen), it asks the site which
 * build is the newest. If it is newer than the one installed, a short question offers to update; the
 * owner says yes, the new version is downloaded and Android's own install screen asks for the last
 * tap. The question comes back at every return to the app until the update is really installed.
 */
object Updater {

    private const val SITE = "https://et-tube.pages.dev/"

    @Volatile private var checking = false
    @Volatile private var busy = false

    /** The question now on screen, and the screen it belongs to. */
    private var question: AlertDialog? = null
    private var askedOn: Activity? = null

    /** The screen in front now: the app may be closed and opened again while the site is answering. */
    private var front: Activity? = null

    /** The test file given by the automatic tests, kept for the returns to the app that follow. */
    private var testUrl: String? = null

    /** An update waiting for the owner to allow installs from this app in Android's settings. */
    private var waitingApk: String? = null

    /**
     * Called when the app is in front on the phone. [cameBack] is true when it was just opened or
     * brought back on screen, and false when only a small window over it was closed.
     * [testInfo] lets the automatic tests use a test file.
     */
    fun check(activity: Activity, cameBack: Boolean, testInfo: String? = null) {
        front = activity
        resumeIfAllowed(activity)
        testInfo?.takeIf { it.startsWith(SITE) }?.let { testUrl = it }
        if (!cameBack || checking || busy) return
        if (question?.isShowing == true && askedOn === activity) return
        checking = true
        val infoUrl = testUrl ?: (SITE + "version.json")
        thread(name = "ettube-update-check") {
            try {
                val info = JSONObject(read(infoUrl))
                val newest = info.getLong("build")
                val version = info.optString("version", "")
                val apk = SITE + info.optString("apk", "ET-Tube.apk").trimStart('/')
                val mine = installedBuild(activity)
                Journal.add("update check mine=$mine newest=$newest")
                if (newest > mine) {
                    activity.runOnUiThread { front?.let { offer(it, version, apk) } }
                }
            } catch (e: Exception) {
                Journal.add("update check failed ${e.javaClass.simpleName}")
            } finally {
                checking = false
            }
        }
    }

    /** The screen is going away: its question goes with it, and the next screen asks again. */
    fun forget(activity: Activity) {
        if (front === activity) front = null
        if (askedOn !== activity) return
        try {
            question?.dismiss()
        } catch (e: Exception) {
        }
        question = null
        askedOn = null
    }

    private fun installedBuild(context: Context): Long {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    }

    private fun read(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000
        c.readTimeout = 10000
        c.setRequestProperty("Cache-Control", "no-cache")
        try {
            return c.inputStream.bufferedReader().readText()
        } finally {
            c.disconnect()
        }
    }

    private fun offer(activity: Activity, version: String, apk: String) {
        if (activity.isFinishing || activity.isDestroyed || busy) return
        askedOn?.let { forget(it) }
        askedOn = activity
        question = AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("יש גרסה חדשה של E.T Tube")
            .setMessage(if (version.isNotEmpty()) "גרסה $version מוכנה. לעדכן עכשיו?" else "לעדכן עכשיו?")
            .setPositiveButton("עדכן") { _, _ -> start(activity, apk) }
            .setNegativeButton("אחר כך", null)
            .show()
        Journal.add("update offered")
    }

    private fun start(activity: Activity, apk: String) {
        if (Build.VERSION.SDK_INT >= 26 && !activity.packageManager.canRequestPackageInstalls()) {
            // Once only: Android asks the owner to allow this app to install its own updates.
            waitingApk = apk
            Journal.add("update needs install permission")
            Toast.makeText(activity, "יש לאשר, ואז לחזור לאפליקציה", Toast.LENGTH_LONG).show()
            try {
                activity.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + activity.packageName)
                    )
                )
            } catch (e: Exception) {
                Journal.add("update settings failed ${e.javaClass.simpleName}")
            }
            return
        }
        install(activity, apk)
    }

    /** Back from Android's settings with the permission given: carry on with the waiting update. */
    private fun resumeIfAllowed(activity: Activity) {
        val apk = waitingApk ?: return
        if (Build.VERSION.SDK_INT >= 26 && !activity.packageManager.canRequestPackageInstalls()) return
        waitingApk = null
        install(activity, apk)
    }

    private fun install(activity: Activity, apk: String) {
        if (busy) return
        busy = true
        Toast.makeText(activity, "מוריד את העדכון…", Toast.LENGTH_LONG).show()
        val app = activity.applicationContext
        thread(name = "ettube-update") {
            try {
                val file = File(app.cacheDir, "update.apk")
                val c = URL(apk).openConnection() as HttpURLConnection
                c.connectTimeout = 15000
                c.readTimeout = 30000
                try {
                    c.inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
                } finally {
                    c.disconnect()
                }
                Journal.add("update downloaded ${file.length() / 1024} KB")

                val installer = app.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(app.packageName)
                // Never ask Android to install without its own question: Samsung refuses the whole update
                // then ("Self update is blocked by unknown source package", 17.12.2026).
                val id = installer.createSession(params)
                installer.openSession(id).use { session ->
                    file.inputStream().use { input ->
                        session.openWrite("ET-Tube.apk", 0, file.length()).use { out ->
                            input.copyTo(out)
                            session.fsync(out)
                        }
                    }
                    var flags = PendingIntent.FLAG_UPDATE_CURRENT
                    if (Build.VERSION.SDK_INT >= 31) flags = flags or PendingIntent.FLAG_MUTABLE
                    val done = PendingIntent.getBroadcast(
                        app, 0, Intent(app, InstallResult::class.java), flags
                    )
                    session.commit(done.intentSender)
                }
                Journal.add("update handed to Android")
            } catch (e: Exception) {
                Journal.add("update failed ${e.javaClass.simpleName}")
                activity.runOnUiThread {
                    Toast.makeText(app, "העדכון לא הצליח. אפשר לנסות שוב מאוחר יותר.", Toast.LENGTH_LONG).show()
                }
            } finally {
                busy = false
                Journal.flush(app)
            }
        }
    }
}

/** Android's answer about the update: shows its confirm screen, or reports how it ended. */
class InstallResult : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)
        Journal.add("update status=$status")
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
            confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(confirm)
            } catch (e: Exception) {
                Journal.add("update confirm failed ${e.javaClass.simpleName}")
            }
        } else if (status != PackageInstaller.STATUS_SUCCESS) {
            // Android's own words for why it refused, kept for reading afterwards.
            val why = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""
            Journal.add("update refused: " + (if (why.length > 90) why.substring(0, 90) else why))
            Toast.makeText(context, "העדכון לא הותקן. נפתח דף ההורדה.", Toast.LENGTH_LONG).show()
            // The other way in: the download page, in the phone's browser.
            try {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://et-tube.pages.dev/"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e: Exception) {
                Journal.add("update page failed ${e.javaClass.simpleName}")
            }
        }
        Journal.flush(context)
    }
}
