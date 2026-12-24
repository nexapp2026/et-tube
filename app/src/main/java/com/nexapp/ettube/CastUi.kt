package com.nexapp.ettube

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * "Send to the screen" on the phone: the strip that offers it, the list of the house's televisions, and
 * the small bar that shows what the chosen television is doing (pause, louder, quieter, stop). The talking
 * to the television itself is in CastEngine.kt.
 *
 * While a television is chosen, whatever is opened on the phone (a video, a song, a channel) goes to
 * the television and stays silent on the phone, as in YouTube's own app. "Stop" gives the picture back
 * to the phone, from where the television had reached.
 *
 * Phone only: the car is never shown any of this.
 */
class CastUi(
    private val activity: MainActivity,
    private val root: FrameLayout,
    private val web: WebView,
    /** Called when the strip or the bar appears or goes, so the page can be kept clear of it. */
    private val changed: () -> Unit
) {
    private val ui = Handler(Looper.getMainLooper())

    /** One thing at a time with the television: every call to it waits for its answer. */
    private val work = Executors.newSingleThreadExecutor()
    private val prefs = activity.getSharedPreferences("cast", Context.MODE_PRIVATE)

    @Volatile
    private var session: CastSession? = null

    /** The television the owner chose and has not stopped: found again when the app comes back. */
    @Volatile
    private var wanted: CastTv? = null

    /** What was sent last ("yt:" + the video, "hls:" + the channel), so nothing is sent twice. */
    @Volatile
    private var sentKey = ""

    /** The address of the channel that was sent: by it the channel is known again on the television. */
    @Volatile
    private var sentSrc = ""

    @Volatile
    private var sending = false

    @Volatile
    private var connecting = false

    @Volatile
    private var released = false

    /** The app is on the phone's screen (not behind another app, not with the screen off). */
    @Volatile
    private var front = false

    private var sheet: FrameLayout? = null
    private var rows: LinearLayout? = null
    private var note: TextView? = null
    private var again: TextView? = null
    private val listed = HashSet<String>()

    private var bar: LinearLayout? = null
    private var barName: TextView? = null
    private var barState: TextView? = null
    private var barPlay: ImageView? = null

    private val ink = 0xFF0F1B30.toInt()
    private val line = 0xFF22304A.toInt()
    private val gold = 0xFFF2B544.toInt()
    private val soft = 0xFF8EA0BF.toInt()
    private val bright = 0xFFE8EEF8.toInt()

    /** True while a television is chosen: also during the seconds it takes to reach it, and while the line is let go. */
    val on: Boolean get() = wanted != null || connecting

    /**
     * Hebrew reads from the right, and this app does not declare right-to-left support (it would turn the menu
     * he knows around), so Android ignores a layout direction here. The things of a row are therefore written in
     * reading order, and this puts the first one on the right.
     */
    private fun fromTheRight(row: LinearLayout) {
        val all = (0 until row.childCount).map { row.getChildAt(it) }
        row.removeAllViews()
        all.reversed().forEach { row.addView(it) }
    }

    private fun dp(v: Int): Int = (v * activity.resources.displayMetrics.density + 0.5f).toInt()

    private fun say(words: String) = Toast.makeText(activity, words, Toast.LENGTH_LONG).show()

    /* ---------- the list of televisions ---------- */

    /** The button was pressed. */
    fun tap() {
        if (sheet != null) {
            closeSheet()
            return
        }
        Journal.add("cast: list opened")
        val cover = FrameLayout(activity).apply {
            setBackgroundColor(0x99000000.toInt())
            setOnClickListener { closeSheet() }
        }
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(14))
            background = GradientDrawable().apply {
                setColor(ink)
                cornerRadii = floatArrayOf(dp(18).toFloat(), dp(18).toFloat(), dp(18).toFloat(), dp(18).toFloat(), 0f, 0f, 0f, 0f)
            }
            // A touch on the panel itself must not close it.
            setOnClickListener { }
        }
        panel.addView(TextView(activity).apply {
            this.text = "שליחה למסך"
            setTextColor(gold)
            textSize = 19f
            gravity = Gravity.RIGHT
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        })
        note = TextView(activity).apply {
            setTextColor(soft)
            textSize = 14f
            gravity = Gravity.RIGHT
            setPadding(0, dp(4), 0, dp(8))
        }
        panel.addView(note)
        rows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(rows)
        again = TextView(activity).apply {
            this.text = "חיפוש חוזר"
            setTextColor(gold)
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(10))
            visibility = View.GONE
            setOnClickListener { search() }
        }
        panel.addView(again)
        cover.addView(
            panel,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        )
        root.addView(cover, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        sheet = cover
        search()
    }

    /** True if the list was open and is now closed (the "back" button). */
    fun closeSheet(): Boolean {
        val s = sheet ?: return false
        root.removeView(s)
        sheet = null
        rows = null
        note = null
        again = null
        return true
    }

    private var searches = 0

    private fun search() {
        val mine = ++searches
        listed.clear()
        rows?.removeAllViews()
        again?.visibility = View.GONE
        wanted?.let { row(it, true) }
        val ip = wifiAddress()
        if (ip == null) {
            note?.text = "הטלפון לא מחובר ל-Wi-Fi של הבית."
            again?.visibility = View.VISIBLE
            Journal.add("cast: no wifi")
            return
        }
        note?.text = "מחפש מסכים…"
        val known = known()
        thread(name = "ettube-cast-find") {
            val found = java.util.Collections.synchronizedList(ArrayList<CastTv>())
            CastFinder.find(ip, known) { tv ->
                found.add(tv)
                ui.post { if (mine == searches) row(tv, false) }
            }
            remember(found)
            ui.post {
                if (mine != searches) return@post
                Journal.add("cast: search found ${found.size}")
                note?.text = if (listed.isEmpty()) "לא נמצא מסך. הטלוויזיה דלוקה ומחוברת לרשת של הבית?" else "בחר מסך:"
                again?.visibility = View.VISIBLE
            }
        }
    }

    private fun row(tv: CastTv, current: Boolean) {
        val list = rows ?: return
        if (!listed.add(tv.host)) return
        val r = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(if (current) 0x29F2B544 else 0xFF17233B.toInt())
            }
        }
        r.addView(ImageView(activity).apply {
            setImageResource(R.drawable.ic_tv)
            imageTintList = ColorStateList.valueOf(if (current) gold else bright)
        }, LinearLayout.LayoutParams(dp(26), dp(26)))
        r.addView(TextView(activity).apply {
            this.text = tv.name
            setTextColor(if (current) gold else bright)
            textSize = 17f
            gravity = Gravity.RIGHT
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setPadding(dp(12), 0, dp(12), 0)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (current) {
            r.addView(TextView(activity).apply {
                this.text = "הפסק"
                setTextColor(gold)
                textSize = 15f
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
            })
            r.setOnClickListener {
                closeSheet()
                stop()
            }
        } else {
            r.setOnClickListener {
                closeSheet()
                choose(tv)
            }
        }
        fromTheRight(r)
        list.addView(r, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })
        if (note?.text == "מחפש מסכים…") note?.text = "בחר מסך:"
    }

    /**
     * The phone's own address on the home network, or null when it is not on it (never the mobile network).
     * Wi-Fi first; a network cable ("eth") counts too: a few phones name their Wi-Fi that way.
     */
    private fun wifiAddress(): String? {
        var cable: String? = null
        try {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                val wifi = ni.name.startsWith("wlan")
                if (!ni.isUp || ni.isLoopback || !(wifi || ni.name.startsWith("eth"))) continue
                for (a in ni.inetAddresses) if (a is Inet4Address && a.isSiteLocalAddress) {
                    if (wifi) return a.hostAddress
                    if (cable == null) cable = a.hostAddress
                }
            }
        } catch (e: Exception) {
        }
        return cable
    }

    /* The televisions seen before are asked first, so the list fills at once. They stay on the phone only. */
    private fun known(): List<CastTv> = try {
        val a = JSONArray(prefs.getString("tvs", "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map { CastTv(it.getString("name"), it.getString("host")) }
    } catch (e: Exception) {
        emptyList()
    }

    private fun remember(found: List<CastTv>) {
        if (found.isEmpty()) return
        try {
            val all = LinkedHashMap<String, CastTv>()
            // A television that got a new address replaces its old line.
            for (tv in known()) if (found.none { it.name == tv.name }) all[tv.host] = tv
            for (tv in found) all[tv.host] = tv
            val a = JSONArray()
            all.values.take(12).forEach { a.put(JSONObject().put("name", it.name).put("host", it.host)) }
            prefs.edit().putString("tvs", a.toString()).apply()
        } catch (e: Exception) {
        }
    }

    /* ---------- sending ---------- */

    /** What the page says is on now: a video, a song, a channel, or nothing. Called off the screen's thread. */
    private fun nowOnPhone(): JSONObject? {
        val wait = CountDownLatch(1)
        var answer: String? = null
        ui.post {
            try {
                web.evaluateJavascript("(function(){try{return window.__etNow?window.__etNow():null}catch(e){return null}})()") {
                    answer = it
                    wait.countDown()
                }
            } catch (e: Exception) {
                wait.countDown()
            }
        }
        wait.await(3, TimeUnit.SECONDS)
        return try {
            val a = answer
            if (a == null || a == "null") null else JSONObject(a)
        } catch (e: Exception) {
            null
        }
    }

    private fun keyOf(item: JSONObject): String =
        if (item.optString("kind") == "yt") "yt:" + item.optString("id") else "hls:" + item.optString("name")

    private fun lineTo(tv: CastTv): CastSession = CastSession(tv) { Journal.add(it) }

    /** A line to a television that is still on what this phone sent, or null. Never from the screen's thread. */
    private fun lineToOurs(tv: CastTv): CastSession? {
        val t = lineTo(tv)
        if (t.open() && t.busy() && t.join() && stillOurs(t)) return t
        t.drop()
        return null
    }

    /** Everything said to a television is said off the screen's thread, one thing after the other. */
    private fun later(job: () -> Unit) {
        try {
            work.execute {
                try {
                    job()
                } catch (e: Exception) {
                    // A fault here must never close the whole app: the television is let go, and the journal says so.
                    Journal.add("cast: fault ${e.javaClass.simpleName}")
                    connecting = false
                    sending = false
                    finding = false
                    ui.post {
                        try {
                            end("cast: let go after a fault", false)
                            hideBar()
                        } catch (x: Exception) {
                        }
                    }
                }
            }
        } catch (e: Exception) {
            // The screen is closing: nothing more is sent.
        }
    }

    private fun moving(s: CastSession): Boolean =
        s.playerState == "PLAYING" || s.playerState == "PAUSED" || s.playerState == "BUFFERING"

    /** Is the television already on this very video or channel? Then it is only taken over, never started afresh. */
    private fun sameOnTv(s: CastSession, item: JSONObject): Boolean {
        if (!moving(s)) return false
        return if (item.optString("kind") == "yt") s.appId == CastSession.YOUTUBE && s.contentId == item.optString("id")
        else s.appId == CastSession.PLAYER && s.contentId == item.optString("src")
    }

    /**
     * Is what the television shows still what this phone sent? A channel is known by its address. YouTube
     * is taken as it is: by now it may be on the next video of the list.
     */
    private fun stillOurs(s: CastSession): Boolean = when {
        sentKey.startsWith("yt:") -> s.appId == CastSession.YOUTUBE
        sentKey.startsWith("hls:") -> s.appId == CastSession.PLAYER && (sentSrc.isEmpty() || s.contentId.isEmpty() || s.contentId == sentSrc)
        else -> true
    }

    /**
     * Nothing is open on the phone, and the television is already playing (the app was closed and opened
     * again, and the owner chose his television to get its buttons back): that is taken as what was sent.
     */
    private fun adopt(s: CastSession) {
        if (!moving(s) || s.contentId.isEmpty()) {
            sentKey = ""
            sentSrc = ""
        } else if (s.appId == CastSession.YOUTUBE) {
            sentKey = "yt:" + s.contentId
            sentSrc = ""
        } else {
            sentKey = "hls:" + s.title
            sentSrc = s.contentId
        }
    }

    private fun choose(tv: CastTv) {
        Journal.add("cast: television chosen")
        val before = wanted
        val old = session
        session = null
        connecting = true
        showBar(tv.name, "מתחבר…")
        later {
            // Another television was playing for this phone: it stops, as it does in YouTube's own app,
            // and the new one carries on from the second the old one had reached.
            var from = -1
            if (before != null && before.host != tv.host) {
                val o = if (old != null && old.alive) old else lineToOurs(before)
                if (o != null) {
                    if (o.appId == CastSession.YOUTUBE) {
                        o.refresh()
                        if (moving(o)) from = o.position.toInt()
                    }
                    o.stopOnTv()
                }
            } else old?.drop()
            val s = lineTo(tv)
            if (!s.open()) {
                s.drop()
                connecting = false
                wanted = null
                forget()
                ui.post {
                    hideBar()
                    tellPage(false, -1.0)
                    say("לא הצלחתי להתחבר למסך. הטלוויזיה דלוקה?")
                }
                return@later
            }
            s.onChange = { ui.post { look() } }
            if (s.busy()) s.join()
            session = s
            wanted = tv
            connecting = false
            val item = nowOnPhone()
            if (item != null && item.optBoolean("ok")) {
                if (sameOnTv(s, item)) {
                    // The app was closed and opened again while the television went on: nothing is sent twice.
                    sentKey = keyOf(item)
                    sentSrc = item.optString("src")
                    keep()
                } else {
                    if (from >= 0 && keyOf(item) == sentKey) item.put("t", from)
                    deliver(s, item)
                }
            } else {
                adopt(s)
                keep()
                ui.post {
                    if (item != null && !item.optBoolean("ok")) say("את הערוץ הזה אי אפשר לשלוח למסך.")
                    else if (!s.busy()) say("מחובר. מה שתפתח עכשיו יתנגן על המסך.")
                }
            }
            ui.post {
                tellPage(true, -1.0)
                look()
            }
        }
    }

    /** The page opened something new while a television is chosen. */
    fun fromPage(json: String) {
        if (wanted == null) return
        val item = try {
            JSONObject(json)
        } catch (e: Exception) {
            return
        }
        if (!item.optBoolean("ok") || keyOf(item) == sentKey) return
        later {
            val s = attached()
            if (s != null) deliver(s, item) else ui.post { end("cast: television not reached", true) }
        }
    }

    /** The open line to the chosen television, opened again if it had fallen. Never from the screen's thread. */
    private fun attached(): CastSession? {
        session?.let { if (it.alive) return it }
        val tv = wanted ?: return null
        val fresh = lineTo(tv)
        if (!fresh.open()) {
            fresh.drop()
            return null
        }
        fresh.onChange = { ui.post { look() } }
        if (fresh.busy()) fresh.join()
        session = fresh
        return fresh
    }

    private fun deliver(s: CastSession, item: JSONObject) {
        sentKey = keyOf(item)
        sentSrc = item.optString("src")
        sending = true
        ui.post { look() }
        val ok = if (item.optString("kind") == "yt") s.youtube(item.optString("id"), item.optInt("t", 0), item.optString("list"))
        else s.stream(item.optString("src"), item.optString("name"), item.optString("logo"))
        sending = false
        if (ok) keep()
        else {
            sentKey = ""
            sentSrc = ""
            ui.post { if (s.alive) say("השליחה למסך לא הצליחה. נסה שוב.") }
        }
        ui.post { look() }
    }

    /** Pause, or go on. */
    private fun toggle() {
        val s = session ?: return
        later { if (s.playerState == "PAUSED" || s.playerState == "IDLE") s.play() else s.pause() }
    }

    /** True while the phone's volume buttons belong to the television. */
    fun hasVolume(): Boolean = session?.alive == true

    /** The phone's own volume buttons move the television's volume while it is the one playing. */
    fun louder(up: Boolean): Boolean {
        val s = session ?: return false
        if (!s.alive) return false
        later { s.louder(if (up) 0.04 else -0.04) }
        return true
    }

    /** The owner's own "stop": the television stops, and the phone carries on from where the television had reached. */
    private fun stop() {
        val tv = wanted ?: return
        Journal.add("cast: stopped by the owner")
        val s = session
        session = null
        wanted = null
        forget()
        hideBar()
        later {
            // The line may have been let go while the app was away: the television is asked once more.
            val live = if (s != null && s.alive) s else lineToOurs(tv)
            var at = -1.0
            if (live != null) {
                if (live.appId == CastSession.YOUTUBE) {
                    live.refresh()
                    if (moving(live)) at = live.position
                } else at = 0.0
                live.stopOnTv()
            }
            sentKey = ""
            sentSrc = ""
            ui.post { tellPage(false, at) }
        }
    }

    /**
     * It is over without the owner having stopped it: the television was switched off, stopped with its own
     * remote, or taken by another phone. The phone never starts playing by itself because of that.
     */
    private fun end(why: String, tell: Boolean) {
        if (wanted == null && session == null) return
        Journal.add(why)
        val s = session
        session = null
        wanted = null
        connecting = false
        if (s != null) later { s.drop() }
        forget()
        hideBar()
        tellPage(false, -1.0)
        sentKey = ""
        sentSrc = ""
        if (tell && front) say("המסך התנתק.")
    }

    /*
     * The page is told when a television takes over (it goes silent) and when that is over. "at" from 0 up:
     * the owner stopped it himself, the phone carries on from that second. Below 0: the phone stays silent.
     */
    private fun tellPage(on: Boolean, at: Double) {
        try {
            web.evaluateJavascript(
                "window.__etCastOn&&window.__etCastOn(" + on + "," + JSONObject.quote(sentKey) + "," + at + ")", null
            )
        } catch (e: Exception) {
        }
    }

    /** A new page was loaded: it starts knowing nothing, so it is told again. */
    fun pageLoaded() {
        if (wanted != null) tellPage(true, -1.0)
    }

    /*
     * The owner sends something to the television and turns the phone off, or goes to another app (Elie,
     * 25.12.2026: "that I can turn the phone off and it goes on"). The television plays by itself, the phone is
     * only its remote control. So when the app leaves the screen the line is let go without a word, and when
     * the app is back the television is asked what it is doing: still ours, the bar is there again.
     */

    /** The app left the phone's screen (screen off, another app, closed). */
    fun wentAway() {
        front = false
        awayAt = System.currentTimeMillis()
        val s = session ?: return
        session = null
        Journal.add("cast: app left the screen, television left playing")
        later { s.drop() }
    }

    /** The app is on the phone's screen again. */
    fun cameBack() {
        front = true
        if (released) return
        val long = awayAt > 0 && System.currentTimeMillis() - awayAt > 30 * 60 * 1000L
        awayAt = 0
        val tv = wanted
        if (tv != null) {
            if (session?.alive != true && !connecting) findAgain(tv, long)
            return
        }
        // The app itself was closed meanwhile (Android does that to a phone left alone): what it had sent is written down.
        if (connecting || wifiAddress() == null) return
        val last = recall() ?: return
        findAgain(last, true)
    }

    private var awayAt = 0L

    @Volatile
    private var finding = false

    /**
     * Looks for the television that was left playing. [quiet]: the app was away for long, or was closed and
     * started afresh. Then nothing is said if the television is not on it any more, and the television must
     * really be playing it: one that only stayed on YouTube's own page is let go, so that the next video
     * opened on the phone is not sent to it by surprise.
     */
    private fun findAgain(tv: CastTv, quiet: Boolean) {
        if (finding || released) return
        finding = true
        val cold = wanted == null
        later {
            var fresh: CastSession? = null
            // A Wi-Fi that has only just come back, a television busy answering: a few tries, some seconds apart.
            for (round in 0 until (if (quiet) 1 else 3)) {
                if (released || (!cold && wanted == null)) break
                val t = lineTo(tv)
                if (t.open()) {
                    fresh = t
                    break
                }
                t.drop()
                if (!quiet) Thread.sleep(1500L * (round + 1))
            }
            val f = fresh
            val ours = f != null && (
                if (sentKey.isEmpty()) !quiet
                else f.busy() && f.join() && stillOurs(f) && (moving(f) || !quiet)
                )
            finding = false
            if (released || (!cold && wanted == null)) {
                // The screen closed, or the owner stopped it, while it was being looked for.
                f?.drop()
                return@later
            }
            if (f != null && ours) {
                f.onChange = { ui.post { look() } }
                if (sentKey.isEmpty() && f.busy()) f.join()
                session = f
                wanted = tv
                Journal.add("cast: found the television again")
                ui.post {
                    tellPage(true, -1.0)
                    look()
                }
            } else {
                f?.drop()
                val why = if (f == null) "cast: television not reached" else "cast: television is on something else"
                if (cold) {
                    Journal.add(why)
                    forget()
                    sentKey = ""
                    sentSrc = ""
                } else ui.post { end(why, !quiet) }
            }
        }
    }

    /* What was sent, and to which television, kept on the phone so that a fresh start of the app can find it again. */
    private fun keep() {
        val tv = wanted ?: return
        try {
            prefs.edit().putString(
                "last",
                JSONObject().put("name", tv.name).put("host", tv.host).put("key", sentKey).put("src", sentSrc)
                    .put("at", System.currentTimeMillis()).toString()
            ).apply()
        } catch (e: Exception) {
        }
    }

    private fun forget() {
        try {
            prefs.edit().remove("last").apply()
        } catch (e: Exception) {
        }
    }

    /** The television that was left playing, if that was within the last six hours and something had been sent to it. */
    private fun recall(): CastTv? = try {
        val o = JSONObject(prefs.getString("last", null) ?: "")
        val key = o.optString("key")
        if (key.isEmpty() || System.currentTimeMillis() - o.optLong("at") > 6 * 3600 * 1000L) {
            forget()
            null
        } else {
            sentKey = key
            sentSrc = o.optString("src")
            CastTv(o.getString("name"), o.getString("host"))
        }
    } catch (e: Exception) {
        null
    }

    /** The screen is closing: the television is left playing. */
    fun release() {
        released = true
        val s = session
        session = null
        if (s != null) later { s.drop() }
        work.shutdown()
    }

    /* ---------- the strip and the bar ---------- */

    /*
     * Elie chose this look on 25.12.2026 (example 3 of three): while a video, a song or a channel that can be
     * sent is on the page, a strip with the words "send to the screen" lies above the menu. Once a television
     * is chosen, the bar takes its place: the television's name, what it is doing, quieter, louder, pause, stop.
     */

    /** True while the page shows something that can be sent. */
    private var can = false
    private var told = false
    private var strip: LinearLayout? = null

    /** The page says whether something that can be sent is on it. */
    fun pageHas(now: Boolean) {
        if (can == now) return
        can = now
        if (!now) told = false
        changed()
    }

    private fun buildStrip(): LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(ink)
        setOnClickListener { tap() }
        addView(View(activity).apply { setBackgroundColor(line) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        row.addView(ImageView(activity).apply {
            setImageResource(R.drawable.ic_cast)
            imageTintList = ColorStateList.valueOf(gold)
        }, LinearLayout.LayoutParams(dp(22), dp(22)))
        row.addView(TextView(activity).apply {
            this.text = "שלח למסך"
            setTextColor(bright)
            textSize = 15f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setPadding(0, 0, dp(10), 0)
        })
        fromTheRight(row)
        addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun icon(drawable: Int, colour: Int, name: String, click: () -> Unit): ImageView = ImageView(activity).apply {
        setImageResource(drawable)
        imageTintList = ColorStateList.valueOf(colour)
        setPadding(dp(10), dp(10), dp(10), dp(10))
        // Read aloud to someone who does not see the screen; never shown.
        contentDescription = name
        setOnClickListener { click() }
    }

    private fun showBar(name: String, state: String) {
        if (bar == null) {
            val b = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), 0, dp(12), 0)
                background = GradientDrawable().apply {
                    setColor(ink)
                    setStroke(dp(1), line)
                }
                setOnClickListener { }
            }
            b.addView(ImageView(activity).apply {
                setImageResource(R.drawable.ic_cast)
                imageTintList = ColorStateList.valueOf(gold)
            }, LinearLayout.LayoutParams(dp(24), dp(24)))
            val words = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(6), 0, dp(10), 0)
                // A touch on the name opens the list: the other televisions, and "stop".
                setOnClickListener { tap() }
            }
            barName = TextView(activity).apply {
                setTextColor(bright)
                textSize = 14f
                gravity = Gravity.RIGHT
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            barState = TextView(activity).apply {
                setTextColor(soft)
                textSize = 12f
                gravity = Gravity.RIGHT
                maxLines = 1
            }
            words.addView(barName)
            words.addView(barState)
            b.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val size = LinearLayout.LayoutParams(dp(44), dp(44))
            b.addView(icon(R.drawable.ic_vol_down, bright, "הנמך") { louder(false) }, size)
            b.addView(icon(R.drawable.ic_vol_up, bright, "הגבר") { louder(true) }, size)
            barPlay = icon(R.drawable.ic_pause, gold, "השהה") { toggle() }
            b.addView(barPlay, size)
            b.addView(icon(R.drawable.ic_close, bright, "הפסק") { stop() }, size)
            fromTheRight(b)
            root.addView(b)
            bar = b
        }
        barName?.text = name
        barState?.text = state
        changed()
    }

    private fun hideBar() {
        val b = bar ?: return
        root.removeView(b)
        bar = null
        barName = null
        barState = null
        barPlay = null
        changed()
    }

    /**
     * Puts the strip, or the bar, where the screen's own menu leaves room: above the bottom menu, or beside the
     * side one ([menu] is that menu's thickness). [shown] false: the menu itself is hidden (full screen, the
     * keyboard) or this is the car's screen, and nothing of this is shown. Returns the room taken at the bottom
     * of the page.
     */
    fun place(side: Boolean, menu: Int, shown: Boolean): Int {
        val b = bar
        val wantStrip = shown && b == null && can && !on
        if (wantStrip && strip == null) {
            strip = buildStrip().also { root.addView(it) }
            if (!told) {
                told = true
                Journal.add("cast: strip shown")
            }
        } else if (!wantStrip) strip?.let {
            root.removeView(it)
            strip = null
        }
        b?.visibility = if (shown) View.VISIBLE else View.GONE
        val view: View? = b ?: strip
        val high = dp(if (b != null) 54 else 44)
        view?.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, high, Gravity.BOTTOM).apply {
            if (side) rightMargin = menu else bottomMargin = menu
        }
        sheet?.bringToFront()
        return if (view != null && shown) high else 0
    }

    /** Shows what the television says it is doing; a television that is gone takes the bar with it. */
    private fun look() {
        val s = session
        if (s == null) {
            // No line just now (the app was away, or it is being looked for): the bar keeps what it said.
            if (!on) hideBar()
            return
        }
        if (!s.alive) {
            session = null
            if (s.lineLost) {
                // Only the line fell (the Wi-Fi, the phone's sleep): the television plays on by itself.
                Journal.add("cast: line fell, television left playing")
                val tv = wanted
                if (front && tv != null) findAgain(tv, false)
                return
            }
            // Stopped with the television's own remote, or another phone sent something else. The line to it
            // is still open, and is of no more use.
            later { s.drop() }
            end("cast: television gone", true)
            return
        }
        val state = when {
            sending -> "שולח למסך…"
            s.playerState == "PLAYING" -> "מתנגן על המסך"
            s.playerState == "PAUSED" -> "מושהה"
            s.playerState == "BUFFERING" -> "טוען…"
            else -> "מחובר"
        }
        showBar(s.tv.name, state)
        val paused = s.playerState == "PAUSED" || s.playerState == "IDLE"
        barPlay?.setImageResource(if (paused) R.drawable.ic_play else R.drawable.ic_pause)
        barPlay?.contentDescription = if (paused) "המשך" else "השהה"
    }
}
