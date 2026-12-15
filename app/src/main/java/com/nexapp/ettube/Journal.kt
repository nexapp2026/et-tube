package com.nexapp.ettube

import android.content.Context
import android.os.Build
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * A short journal of what the phone did while the app was on a screen: started, stopped, screen
 * off, video paused. It is the only way to see, from a desk, what happened in the car.
 *
 * Nothing personal goes in: no addresses, no titles, no account. Lines are also written to logcat.
 */
object Journal {

    private const val ENDPOINT = "https://et-tube.pages.dev/journal"
    private const val MAX_LINES = 600

    private val lines = ArrayList<String>()
    @Volatile private var sending = false

    /** The free storage behind the journal allows few writes a day: one batch a minute at most. */
    private const val MIN_GAP_MS = 60_000L
    @Volatile private var lastSent = 0L
    private var installId: String? = null

    fun add(event: String) {
        Log.i("ETTube", event)
        synchronized(lines) {
            if (lines.size < MAX_LINES) lines.add("${System.currentTimeMillis()} $event")
        }
    }

    private fun id(context: Context): String {
        installId?.let { return it }
        val prefs = context.getSharedPreferences("journal", Context.MODE_PRIVATE)
        var value = prefs.getString("id", null)
        if (value == null) {
            value = java.util.UUID.randomUUID().toString().substring(0, 8)
            prefs.edit().putString("id", value).apply()
        }
        installId = value
        return value
    }

    /** Sends what has been collected. Lines are only dropped once the server has taken them. */
    fun flush(context: Context) {
        if (sending) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (lastSent != 0L && now - lastSent < MIN_GAP_MS) return
        val batch: List<String>
        synchronized(lines) {
            if (lines.isEmpty()) return
            batch = ArrayList(lines)
        }
        sending = true
        lastSent = now
        val app = context.applicationContext
        thread {
            try {
                val version = try {
                    app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "?"
                } catch (e: Exception) {
                    "?"
                }
                val body = JSONObject()
                    .put("id", id(app))
                    .put("v", version)
                    .put("model", Build.MODEL)
                    .put("sdk", Build.VERSION.SDK_INT)
                    .put("lines", JSONArray(batch))
                    .toString()
                val conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("x-ettube", "1")
                }
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val ok = conn.responseCode in 200..299
                conn.disconnect()
                if (ok) {
                    synchronized(lines) {
                        var n = batch.size
                        while (n > 0 && lines.isNotEmpty()) {
                            lines.removeAt(0)
                            n--
                        }
                    }
                }
            } catch (e: Exception) {
                // No network right now: the lines stay and go with the next batch.
            } finally {
                sending = false
            }
        }
    }
}
