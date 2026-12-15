package com.nexapp.ettube

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.Settings
import android.telephony.TelephonyManager
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.concurrent.thread

/**
 * Who is calling, over the video on the car screen.
 *
 * Android Auto does not show an incoming call over the app, and the phone is dimmed to black while the
 * car plays. So the app says it itself: the name from the contacts and the number, on top of
 * everything, for as long as the phone rings. A touch puts it away. The phone's own screen also gets
 * its normal light back during a call.
 *
 * The name and the number are only drawn on the screen: never in the journal, never sent, never saved.
 */
class CallBanner(private val activity: Activity, private val root: FrameLayout, private val onCar: () -> Boolean) {

    private val permissions = arrayOf(
        Manifest.permission.READ_PHONE_STATE,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.READ_CONTACTS
    )
    private val handler = Handler(Looper.getMainLooper())
    private var card: View? = null
    private lateinit var title: TextView
    private lateinit var detail: TextView
    private var ringing = false
    private var asked = false
    private var registered = false

    private val calls = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
            DimActivity.current?.lightUp(state != TelephonyManager.EXTRA_STATE_IDLE)
            if (state != TelephonyManager.EXTRA_STATE_RINGING) {
                if (ringing) Journal.add("call: no longer ringing")
                ringing = false
                hide()
                return
            }
            // Android tells it twice: once without the number, once with it, in any order.
            if (!ringing) {
                ringing = true
                Journal.add("call: ringing onCar=${onCar()}")
                if (onCar()) show()
            }
            @Suppress("DEPRECATION")
            val known = intent.hasExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
            @Suppress("DEPRECATION")
            val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER).orEmpty()
            if (known && card != null) {
                if (number.isBlank()) title.text = "מספר חסוי" else fill(number)
            }
        }
    }

    fun start() {
        val filter = IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED)
        try {
            // Only Android itself can send this message, so it is safe to listen to it openly.
            if (Build.VERSION.SDK_INT >= 33) activity.registerReceiver(calls, filter, Context.RECEIVER_EXPORTED)
            else activity.registerReceiver(calls, filter)
            registered = true
        } catch (e: Exception) {
            Journal.add("call: not listening ${e.javaClass.simpleName}")
        }
    }

    fun stop() {
        hide()
        if (registered) try {
            activity.unregisterReceiver(calls)
        } catch (e: Exception) {
        }
        registered = false
    }

    private fun granted(p: String) = activity.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** On the phone only: asks for the three permissions, once per opening and three times at most. */
    fun askOnPhone() {
        if (asked || permissions.all { granted(it) }) return
        val prefs = activity.getSharedPreferences("ettube", Context.MODE_PRIVATE)
        val times = prefs.getInt("asked_calls", 0)
        if (times >= 3) return
        asked = true
        prefs.edit().putInt("asked_calls", times + 1).apply()
        try {
            AlertDialog.Builder(activity)
                .setTitle("לראות באוטו מי מתקשר")
                .setMessage(
                    "כדי להראות את השם והמספר מעל הסרטון, האפליקציה צריכה גישה לשיחות, ליומן השיחות " +
                        "ולאנשי הקשר.\n\nהכול נשאר בטלפון. שום דבר לא נשמר ולא נשלח.\n\n" +
                        "לחץ \"המשך\" ואשר את כל הבקשות."
                )
                .setPositiveButton("המשך") { _, _ ->
                    val refused = times > 0 && permissions.any {
                        !granted(it) && !activity.shouldShowRequestPermissionRationale(it)
                    }
                    // Refused for good earlier: Android no longer asks, only its settings page can.
                    if (refused) activity.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}"))
                    ) else activity.requestPermissions(permissions, 8)
                }
                .setNegativeButton("לא עכשיו", null)
                .show()
        } catch (e: Exception) {
            Journal.add("call: could not ask ${e.javaClass.simpleName}")
        }
    }

    private fun fill(number: String) {
        // Numbers are written left to right, also inside Hebrew.
        val shown = "\u2066$number\u2069"
        title.text = shown
        detail.visibility = View.GONE
        if (!granted(Manifest.permission.READ_CONTACTS)) return
        thread {
            val name = try {
                activity.contentResolver.query(
                    Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)),
                    arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null
                )?.use { if (it.moveToFirst()) it.getString(0) else null }
            } catch (e: Exception) {
                null
            }
            handler.post {
                if (ringing && card != null && !name.isNullOrBlank()) {
                    title.text = name
                    detail.text = shown
                    detail.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun dp(v: Int) = (v * activity.resources.displayMetrics.density + 0.5f).toInt()

    private fun line(size: Float, colour: Int, bold: Boolean) = TextView(activity).apply {
        textSize = size
        setTextColor(colour)
        typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun show() {
        hide()
        title = line(30f, 0xFFFFFFFF.toInt(), true)
        detail = line(20f, 0xFFD8CFBF.toInt(), false).apply { visibility = View.GONE }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            minimumWidth = dp(340)
            setPadding(dp(32), dp(14), dp(32), dp(16))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(0xF5120F0B.toInt())
                setStroke(dp(2), 0xFFE0A526.toInt())
            }
            // Above the full-screen video, whichever of the two came last.
            translationZ = dp(40).toFloat()
            addView(line(16f, 0xFFE0A526.toInt(), true).apply { text = "שיחה נכנסת" })
            addView(title)
            addView(detail)
            setOnClickListener { hide() }
        }
        title.text = "מישהו מתקשר"
        root.addView(
            box,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply { topMargin = dp(14); leftMargin = dp(14); rightMargin = dp(14) }
        )
        card = box
    }

    private fun hide() {
        card?.let { root.removeView(it) }
        card = null
    }
}
