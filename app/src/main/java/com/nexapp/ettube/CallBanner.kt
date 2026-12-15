package com.nexapp.ettube

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ComponentName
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
import android.telephony.PhoneStateListener
import android.telephony.SubscriptionManager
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
 * Ordinary calls come from the phone itself, calls of WhatsApp and the like from [CallNotices].
 *
 * Android Auto does not show an incoming call over the app, and the phone is dimmed to black while the
 * car plays. So the app says it itself: the name from the contacts and the number, on top of
 * everything, for as long as the phone rings. A touch puts it away. The phone's own screen also gets
 * its normal light back during a call.
 *
 * The name and the number are only drawn on the screen: never in the journal, never sent, never saved.
 */
class CallBanner(
    private val activity: Activity,
    private val root: FrameLayout,
    private val onCar: () -> Boolean,
    private val onCall: (Boolean) -> Unit
) {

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

    private var inCall = false
    private var phoneActive = false
    /** Calls of other apps (WhatsApp): which are going on, and which of them is ringing on screen. */
    private val appCalls = HashSet<String>()
    private var appRinging: String? = null

    /*
     * Two ways of hearing about a call. The direct one (a listener on each SIM) is immediate. The
     * system-wide message came seconds late, or after the ringing had ended, on a busy phone: it is
     * only the second chance.
     */
    private val listeners = ArrayList<Pair<TelephonyManager, PhoneStateListener>>()

    private val calls = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // Late news is checked against what the phone says right now.
            val state = when (intent.getStringExtra(TelephonyManager.EXTRA_STATE)) {
                TelephonyManager.EXTRA_STATE_RINGING -> TelephonyManager.CALL_STATE_RINGING
                TelephonyManager.EXTRA_STATE_OFFHOOK -> TelephonyManager.CALL_STATE_OFFHOOK
                TelephonyManager.EXTRA_STATE_IDLE -> TelephonyManager.CALL_STATE_IDLE
                else -> return
            }
            val now = try {
                @Suppress("DEPRECATION")
                (activity.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager).callState
            } catch (e: Exception) {
                state
            }
            if (listeners.isNotEmpty() && state != now) return
            @Suppress("DEPRECATION")
            val number = if (intent.hasExtra(TelephonyManager.EXTRA_INCOMING_NUMBER))
                intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER).orEmpty() else null
            changed(state, number)
        }
    }

    /** [number]: null when Android did not say, empty when the caller hides it. */
    private fun changed(state: Int, number: String?) {
        phoneActive = state != TelephonyManager.CALL_STATE_IDLE
        refresh()
        if (state != TelephonyManager.CALL_STATE_RINGING) {
            if (ringing) {
                Journal.add("call: no longer ringing")
                ringing = false
                hide()
            }
            return
        }
        if (!ringing) {
            ringing = true
            Journal.add("call: ringing onCar=${onCar()}")
            appRinging = null
            if (onCar()) show("שיחה נכנסת")
        }
        if (number != null && card != null) {
            if (number.isBlank()) title.text = "מספר חסוי" else fill(number)
        }
    }

    private fun refresh() {
        val active = phoneActive || appCalls.isNotEmpty()
        if (active == inCall) return
        inCall = active
        DimActivity.current?.lightUp(active)
        onCall(active)
    }

    fun appRings(key: String, who: String, app: String) {
        // The same notification comes again and again while it rings: one banner, not a blinking one.
        val again = key in appCalls
        appCalls.add(key)
        refresh()
        if (again || ringing) return
        Journal.add("call: an app rings onCar=${onCar()}")
        if (!onCar()) return
        appRinging = key
        show(if (app.isBlank()) "שיחה נכנסת" else "שיחה נכנסת ב-\u2068$app\u2069")
        if (who.isNotBlank()) title.text = who
    }

    fun appTalks(key: String) {
        appCalls.add(key)
        refresh()
        // Some apps replace the ringing notice with another one, under another name.
        if (appRinging != null) {
            appRinging = null
            hide()
        }
    }

    fun appEnded(key: String) {
        appCalls.remove(key)
        if (appRinging == key) {
            Journal.add("call: the app no longer rings")
            appRinging = null
            hide()
        }
        refresh()
    }

    fun start() {
        CallNotices.listener = this
        val filter = IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED)
        try {
            // Only Android itself can send this message, so it is safe to listen to it openly.
            if (Build.VERSION.SDK_INT >= 33) activity.registerReceiver(calls, filter, Context.RECEIVER_EXPORTED)
            else activity.registerReceiver(calls, filter)
            registered = true
        } catch (e: Exception) {
            Journal.add("call: no messages ${e.javaClass.simpleName}")
        }
        listen()
    }

    /** The direct way. Needs the permission, so it is tried again each time the app comes forward. */
    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    fun listen() {
        if (listeners.isNotEmpty() || !granted(Manifest.permission.READ_PHONE_STATE)) return
        try {
            val base = activity.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
            val sims = try {
                (activity.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager)
                    .activeSubscriptionInfoList?.map { base.createForSubscriptionId(it.subscriptionId) }
            } catch (e: Exception) {
                null
            }
            for (phone in if (sims.isNullOrEmpty()) listOf(base) else sims) {
                val l = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, number: String?) {
                        // Without access to the call log Android hands over an empty number.
                        val known = granted(Manifest.permission.READ_CALL_LOG) && !number.isNullOrBlank()
                        changed(state, if (known) number else null)
                    }
                }
                phone.listen(l, PhoneStateListener.LISTEN_CALL_STATE)
                listeners.add(phone to l)
            }
            Journal.add("call: listening on ${listeners.size}")
        } catch (e: Exception) {
            Journal.add("call: not listening ${e.javaClass.simpleName}")
        }
    }

    fun stop() {
        if (CallNotices.listener === this) CallNotices.listener = null
        hide()
        for ((phone, l) in listeners) try {
            @Suppress("DEPRECATION")
            phone.listen(l, PhoneStateListener.LISTEN_NONE)
        } catch (e: Exception) {
        }
        listeners.clear()
        if (registered) try {
            activity.unregisterReceiver(calls)
        } catch (e: Exception) {
        }
        registered = false
    }

    private fun granted(p: String) = activity.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** On the phone only: asks for the three permissions, once per opening and three times at most. */
    fun askOnPhone() {
        if (asked) return
        if (permissions.all { granted(it) }) {
            askForApps()
            return
        }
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

    private fun hearsApps(): Boolean = try {
        (activity.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .isNotificationListenerAccessGranted(ComponentName(activity, CallNotices::class.java))
    } catch (e: Exception) {
        true
    }

    /*
     * WhatsApp calls need the notifications. Android blocks that switch for an app that did not come
     * from a store, until the owner himself allows it on the app's page: the second button goes there.
     */
    private fun askForApps() {
        if (Build.VERSION.SDK_INT < 27 || hearsApps()) return
        val prefs = activity.getSharedPreferences("ettube", Context.MODE_PRIVATE)
        val times = prefs.getInt("asked_app_calls", 0)
        if (times >= 6) return
        asked = true
        prefs.edit().putInt("asked_app_calls", times + 1).apply()
        try {
            AlertDialog.Builder(activity)
                .setTitle("גם שיחות WhatsApp")
                .setMessage(
                    "1. לחץ \"להפעיל\" והדלק את המתג של E.T Tube.\n\n" +
                        "2. אם הטלפון חוסם: חזור לכאן ולחץ \"הטלפון חוסם\". בדף שנפתח לחץ על שלוש הנקודות " +
                        "למעלה, ואז \u2068Autoriser les paramètres restreints\u2069. אחר כך פתח שוב את E.T Tube " +
                        "ולחץ \"להפעיל\".\n\n" +
                        "האפליקציה מסתכלת רק על שיחות. הודעות לא נקראות, לא נשמרות ולא נשלחות."
                )
                .setPositiveButton("להפעיל") { _, _ ->
                    asked = false
                    val me = ComponentName(activity, CallNotices::class.java).flattenToString()
                    try {
                        if (Build.VERSION.SDK_INT < 30) throw IllegalStateException()
                        activity.startActivity(
                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, me)
                        )
                    } catch (e: Exception) {
                        activity.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    }
                }
                .setNeutralButton("הטלפון חוסם") { _, _ ->
                    asked = false
                    activity.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}"))
                    )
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

    private fun show(heading: String) {
        hide()
        title = line(42f, 0xFFFFFFFF.toInt(), true)
        detail = line(28f, 0xFFD8CFBF.toInt(), false).apply { visibility = View.GONE }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            minimumWidth = dp(460)
            setPadding(dp(32), dp(14), dp(32), dp(16))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(0xF5120F0B.toInt())
                setStroke(dp(2), 0xFFE0A526.toInt())
            }
            // Above the full-screen video, whichever of the two came last.
            translationZ = dp(40).toFloat()
            addView(line(20f, 0xFFE0A526.toInt(), true).apply { text = heading })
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
