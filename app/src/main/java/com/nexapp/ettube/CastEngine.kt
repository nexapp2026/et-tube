package com.nexapp.ettube

import org.json.JSONObject
import java.io.DataInputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/*
 * "Send to the screen": what plays on the phone goes on a television of the house, the way YouTube's
 * own button does it (Elie, 24.12.2026). Nothing is installed on the television: it only has to have
 * Chromecast built in, as both of his have. He asked for exactly that: no app of ours on the TVs.
 *
 *   - A YouTube video or song: the television's own YouTube plays it. The television gives the number
 *     of its screen over the Chromecast line, and YouTube's "lounge" (the service its own apps use to
 *     send to a screen) is told which video, and from which second. That service is not a public one:
 *     if Google changes it, this is the part that stops working.
 *   - A television channel: Chromecast's own standard player is given the channel's address.
 *
 * This file has nothing of Android in it, on purpose: the very same code is run from the PC against the
 * real televisions (tools/cast-test), which is the only way to try it without the phone in hand.
 */

/** A television that can receive: its name as the house knows it, and where it is on the network. */
data class CastTv(val name: String, val host: String)

object CastFinder {

    private const val DIAL = "urn:dial-multiscreen-org:service:dial:1"

    /**
     * Looks for the televisions of the house and calls [found] once for each (from other threads).
     * Returns when the search is over, a few seconds at most.
     *
     * Three ways at once, because a home network does not always let every one through: the
     * televisions seen last time, a call to all ("who can receive?"), and a walk over the house's
     * addresses. [localIp] is the phone's own Wi-Fi address; without Wi-Fi there is no search.
     */
    fun find(localIp: String?, known: List<CastTv>, found: (CastTv) -> Unit) {
        val asked = ConcurrentHashMap<String, Boolean>()
        val pool = Executors.newFixedThreadPool(48)
        // Nothing here may ever throw out of its thread: on a phone that closes the whole app.
        val look = { host: String ->
            if (asked.putIfAbsent(host, true) == null) try {
                pool.execute {
                    try {
                        nameOf(host)?.let { found(CastTv(it, host)) }
                    } catch (e: Exception) {
                    }
                }
            } catch (e: Exception) {
                // The search is already over: a television that answers this late is for the next search.
                asked.remove(host)
            }
        }
        try {
            known.forEach { look(it.host) }
            if (localIp != null) {
                pool.execute { callAll(localIp, look) }
                val base = localIp.substringBeforeLast('.', "")
                if (base.count { it == '.' } == 2) for (i in 1..254) {
                    val host = "$base.$i"
                    if (host != localIp) pool.execute {
                        try {
                            if (!asked.containsKey(host) && answers(host, 8009, 350)) look(host)
                        } catch (e: Exception) {
                        }
                    }
                }
            }
            // The walk hands its finds to the same pool: wait for it to go quiet, not only to empty once.
            Thread.sleep(2600)
        } catch (e: Exception) {
        } finally {
            pool.shutdown()
            try {
                pool.awaitTermination(4, TimeUnit.SECONDS)
            } catch (e: Exception) {
            }
        }
    }

    /** The name the television gives itself ("Living room TV"), or null if nothing of the kind is there. */
    fun nameOf(host: String): String? = try {
        val c = URL("http://$host:8008/setup/eureka_info?params=name").openConnection() as HttpURLConnection
        c.connectTimeout = 1200
        c.readTimeout = 1800
        try {
            if (c.responseCode == 200) JSONObject(c.inputStream.bufferedReader().readText()).optString("name").takeIf { it.isNotBlank() }
            else null
        } finally {
            c.disconnect()
        }
    } catch (e: Exception) {
        null
    }

    private fun answers(host: String, port: Int, waitMs: Int): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(host, port), waitMs) }
        true
    } catch (e: Exception) {
        false
    }

    /** One question to the whole house; every device that can receive answers with its address. */
    private fun callAll(localIp: String, look: (String) -> Unit) {
        try {
            DatagramSocket(InetSocketAddress(InetAddress.getByName(localIp), 0)).use { s ->
                val q = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 1\r\nST: $DIAL\r\n\r\n")
                    .toByteArray(Charsets.US_ASCII)
                val to = InetAddress.getByName("239.255.255.250")
                s.send(DatagramPacket(q, q.size, to, 1900))
                s.send(DatagramPacket(q, q.size, to, 1900))
                s.soTimeout = 400
                val buf = ByteArray(2048)
                val until = System.currentTimeMillis() + 2200
                while (System.currentTimeMillis() < until) {
                    try {
                        val p = DatagramPacket(buf, buf.size)
                        s.receive(p)
                        p.address?.hostAddress?.let(look)
                    } catch (e: SocketTimeoutException) {
                    }
                }
            }
        } catch (e: Exception) {
        }
    }
}

/**
 * The Chromecast line to one television: a protected connection on which short messages go both ways,
 * each with the name of the subject it belongs to ("namespace") and a small text in JSON.
 */
internal class CastLink(private val host: String, private val log: (String) -> Unit) {

    private var socket: SSLSocket? = null
    private var out: OutputStream? = null
    private val numbers = AtomicInteger(1)
    private val waiting = ConcurrentHashMap<Int, Pair<CountDownLatch, Array<JSONObject?>>>()
    private val joined = HashSet<String>()

    @Volatile
    var open = false
        private set

    @Volatile
    private var heard = 0L

    /** Every message of the television: subject, who sent it, what it says. */
    var onMessage: ((String, String, JSONObject) -> Unit)? = null

    /** The line fell by itself (the television was switched off, the Wi-Fi went away). */
    var onLost: (() -> Unit)? = null

    fun connect(): Boolean {
        return try {
            // A television signs its line with a certificate of its own that no authority knows, so
            // there is nothing to check it against. This only ever talks to a device inside the house.
            val anyone = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {}
                override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
            }
            val context = SSLContext.getInstance("TLS")
            context.init(null, arrayOf(anyone), SecureRandom())
            val plain = Socket()
            plain.connect(InetSocketAddress(host, 8009), 4000)
            val s = context.socketFactory.createSocket(plain, host, 8009, true) as SSLSocket
            s.soTimeout = 8000
            s.startHandshake()
            s.soTimeout = 0
            socket = s
            out = s.outputStream
            open = true
            heard = System.currentTimeMillis()
            Thread({ read(s) }, "ettube-cast-read").apply { isDaemon = true }.start()
            Thread({ beat() }, "ettube-cast-beat").apply { isDaemon = true }.start()
            join(PLATFORM)
            true
        } catch (e: Exception) {
            log("cast: no line ${e.javaClass.simpleName}")
            close(false)
            false
        }
    }

    /** Before talking to the television itself, or to an app on it, it must be told "I am here". */
    fun join(to: String) {
        synchronized(joined) { if (!joined.add(to)) return }
        send(NS_CONNECTION, to, JSONObject().put("type", "CONNECT").put("origin", JSONObject()))
    }

    fun send(namespace: String, to: String, data: JSONObject): Boolean {
        val o = out ?: return false
        return try {
            val bytes = pack("sender-0", to, namespace, data.toString())
            synchronized(o) {
                o.write(byteArrayOf((bytes.size ushr 24).toByte(), (bytes.size ushr 16).toByte(), (bytes.size ushr 8).toByte(), bytes.size.toByte()))
                o.write(bytes)
                o.flush()
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    /** A question that waits for its own answer (the television repeats the question's number). */
    fun ask(namespace: String, to: String, data: JSONObject, waitMs: Long): JSONObject? {
        val n = numbers.getAndIncrement()
        val slot = Pair(CountDownLatch(1), arrayOfNulls<JSONObject>(1))
        waiting[n] = slot
        try {
            if (!send(namespace, to, data.put("requestId", n))) return null
            slot.first.await(waitMs, TimeUnit.MILLISECONDS)
            return slot.second[0]
        } finally {
            waiting.remove(n)
        }
    }

    /**
     * [goodbye] true: the apps are told that the phone leaves. The standard player then closes itself,
     * so it is only said when the television should stop. Without it the television goes on playing.
     */
    fun close(goodbye: Boolean) {
        val was = open
        open = false
        if (was && goodbye) {
            val all = synchronized(joined) { ArrayList(joined) }
            all.forEach { send(NS_CONNECTION, it, JSONObject().put("type", "CLOSE")) }
        }
        try {
            socket?.close()
        } catch (e: Exception) {
        }
        socket = null
        out = null
        waiting.values.forEach { it.first.countDown() }
    }

    private fun read(s: SSLSocket) {
        try {
            val input = DataInputStream(s.inputStream)
            while (open && socket === s) {
                val size = input.readInt()
                if (size <= 0 || size > 512 * 1024) break
                val bytes = ByteArray(size)
                input.readFully(bytes)
                heard = System.currentTimeMillis()
                val m = unpack(bytes)
                val text = m[3] ?: continue
                val data = try {
                    JSONObject(text)
                } catch (e: Exception) {
                    continue
                }
                val namespace = m[2] ?: ""
                val from = m[0] ?: ""
                if (namespace == NS_HEARTBEAT) {
                    if (data.optString("type") == "PING") send(NS_HEARTBEAT, from, JSONObject().put("type", "PONG"))
                    continue
                }
                try {
                    onMessage?.invoke(namespace, from, data)
                } catch (e: Exception) {
                }
                val n = data.optInt("requestId", 0)
                if (n != 0) waiting[n]?.let {
                    it.second[0] = data
                    it.first.countDown()
                }
            }
        } catch (e: Exception) {
        }
        if (socket === s && open) {
            close(false)
            onLost?.invoke()
        }
    }

    /** The television closes a line that stays silent, and a television that went off must be noticed. */
    private fun beat() {
        val mine = socket
        while (open && socket === mine) {
            try {
                Thread.sleep(5000)
            } catch (e: Exception) {
                return
            }
            if (!open || socket !== mine) return
            if (System.currentTimeMillis() - heard > 20000 || !send(NS_HEARTBEAT, PLATFORM, JSONObject().put("type", "PING"))) {
                close(false)
                onLost?.invoke()
                return
            }
        }
    }

    /*
     * The envelope of a message (Google's "protocol buffers", by hand: six small fields).
     * 1 version, 2 from, 3 to, 4 subject, 5 kind of content (0 = text), 6 the text.
     */
    private fun pack(from: String, to: String, namespace: String, text: String): ByteArray {
        val b = java.io.ByteArrayOutputStream()
        fun number(v: Int) {
            var x = v
            while (x >= 0x80) {
                b.write((x and 0x7F) or 0x80)
                x = x ushr 7
            }
            b.write(x)
        }
        fun words(tag: Int, s: String) {
            val bytes = s.toByteArray(Charsets.UTF_8)
            b.write(tag)
            number(bytes.size)
            b.write(bytes)
        }
        b.write(0x08); b.write(0)
        words(0x12, from)
        words(0x1A, to)
        words(0x22, namespace)
        b.write(0x28); b.write(0)
        words(0x32, text)
        return b.toByteArray()
    }

    /** Back from the envelope: [from, to, subject, text]. */
    private fun unpack(bytes: ByteArray): Array<String?> {
        val got = arrayOfNulls<String>(4)
        var p = 0
        fun number(): Int {
            var v = 0
            var shift = 0
            while (p < bytes.size) {
                val c = bytes[p++].toInt() and 0xFF
                if (shift < 32) v = v or ((c and 0x7F) shl shift)
                shift += 7
                if (c < 0x80) break
            }
            return v
        }
        while (p < bytes.size) {
            val tag = number()
            val field = tag ushr 3
            when (tag and 7) {
                0 -> number()
                2 -> {
                    val n = number()
                    if (n < 0 || p + n > bytes.size) return got
                    if (field in 2..4) got[field - 2] = String(bytes, p, n, Charsets.UTF_8)
                    else if (field == 6) got[3] = String(bytes, p, n, Charsets.UTF_8)
                    p += n
                }
                1 -> p += 8
                5 -> p += 4
                else -> return got
            }
        }
        return got
    }

    companion object {
        const val PLATFORM = "receiver-0"
        const val NS_CONNECTION = "urn:x-cast:com.google.cast.tp.connection"
        const val NS_HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat"
        const val NS_RECEIVER = "urn:x-cast:com.google.cast.receiver"
        const val NS_MEDIA = "urn:x-cast:com.google.cast.media"
        const val NS_YOUTUBE = "urn:x-cast:com.google.youtube.mdx"
    }
}

/**
 * One television being sent to. Every call here waits for the television (a second or several): never
 * call from the screen's own thread.
 */
class CastSession(val tv: CastTv, private val log: (String) -> Unit) {

    private val link = CastLink(tv.host, log)

    /** What the television says it is doing. Read from any thread. */
    @Volatile var appId = ""; private set
    @Volatile var playerState = ""; private set      // PLAYING, PAUSED, BUFFERING, IDLE or nothing yet
    @Volatile var position = 0.0; private set         // seconds
    @Volatile var duration = 0.0; private set
    @Volatile var volume = -1.0; private set          // 0..1
    @Volatile var muted = false; private set
    @Volatile var title = ""; private set

    /** What is on there: the video's own number for YouTube, the channel's address for the standard player. */
    @Volatile var contentId = ""; private set

    /** False once the line is gone, or the television took something else on its screen. */
    @Volatile var alive = false; private set

    /**
     * True when it was only the line that fell (the phone went to sleep, the Wi-Fi went away). The
     * television does not stop for that: it plays by itself, and can be found again later.
     */
    @Volatile var lineLost = false; private set

    /** Something above changed. Called from another thread. */
    var onChange: (() -> Unit)? = null

    @Volatile private var sessionId = ""
    @Volatile private var transportId = ""
    @Volatile private var mediaSession = -1
    @Volatile private var screenId = ""
    @Volatile private var mine = ""                   // the app this session started on the television
    @Volatile private var loungeToken = ""
    @Volatile private var loungeFor = ""

    fun open(): Boolean {
        link.onMessage = { namespace, _, data -> hear(namespace, data) }
        link.onLost = {
            lineLost = true
            alive = false
            log("cast: line lost")
            onChange?.invoke()
        }
        if (!link.connect()) return false
        alive = true
        link.ask(CastLink.NS_RECEIVER, CastLink.PLATFORM, JSONObject().put("type", "GET_STATUS"), 4000)
        return link.open
    }

    /** True when the television is already showing something sent by an app like this one. */
    fun busy(): Boolean = appId == YOUTUBE || appId == PLAYER

    /** Takes over what is already playing there (the app was closed and opened again). */
    fun join(): Boolean {
        if (!busy() || transportId.isEmpty()) return false
        mine = appId
        link.join(transportId)
        refresh()
        return true
    }

    /** A YouTube video (or a song of YouTube Music), from second [start]. [list]: its playlist, or "". */
    fun youtube(videoId: String, start: Int, list: String): Boolean {
        if (!start(YOUTUBE)) return false
        var tries = 0
        while (screenId.isEmpty() && tries++ < 16 && link.open) {
            link.send(CastLink.NS_YOUTUBE, transportId, JSONObject().put("type", "getMdxSessionStatus"))
            for (i in 0 until 10) if (screenId.isEmpty()) Thread.sleep(100)
        }
        if (screenId.isEmpty()) {
            log("cast: youtube gave no screen")
            return false
        }
        val ok = Lounge.play(this, videoId, start, list)
        log(if (ok) "cast: youtube sent" else "cast: youtube refused")
        return ok
    }

    /** A television channel (an HLS address), with its name and logo for the waiting screen. */
    fun stream(url: String, name: String, logo: String): Boolean {
        if (!start(PLAYER)) return false
        val meta = JSONObject().put("metadataType", 0).put("title", name)
        if (logo.startsWith("https://")) meta.put("images", org.json.JSONArray().put(JSONObject().put("url", logo)))
        val media = JSONObject().put("contentId", url).put("contentType", "application/x-mpegURL")
            .put("streamType", "LIVE").put("metadata", meta)
        val answer = link.ask(
            CastLink.NS_MEDIA, transportId,
            JSONObject().put("type", "LOAD").put("sessionId", sessionId).put("media", media).put("autoplay", true),
            15000
        )
        val ok = answer?.optString("type") == "MEDIA_STATUS"
        log(if (ok) "cast: channel sent" else "cast: channel refused ${answer?.optString("type") ?: "no answer"}")
        return ok
    }

    fun play() = media("PLAY")
    fun pause() = media("PAUSE")

    fun seek(seconds: Double) {
        if (mediaSession < 0) return
        link.ask(
            CastLink.NS_MEDIA, transportId,
            JSONObject().put("type", "SEEK").put("mediaSessionId", mediaSession).put("currentTime", seconds), 4000
        )
    }

    /** Louder or quieter on the television itself: [step] is a part of the whole range (0.05 = one notch). */
    fun louder(step: Double) {
        val now = if (volume < 0) 0.2 else volume
        val want = minOf(1.0, maxOf(0.0, now + step))
        volume = want
        link.ask(
            CastLink.NS_RECEIVER, CastLink.PLATFORM,
            JSONObject().put("type", "SET_VOLUME").put("volume", JSONObject().put("level", want)), 3000
        )
    }

    /** Asks the television where the video is now. */
    fun refresh() {
        if (transportId.isEmpty()) return
        link.ask(CastLink.NS_MEDIA, transportId, JSONObject().put("type", "GET_STATUS"), 2500)
    }

    /** Stops what this session put on the television; its screen goes back to where it was. */
    fun stopOnTv() {
        mine = ""
        if (link.open && sessionId.isNotEmpty() && busy()) {
            link.ask(CastLink.NS_RECEIVER, CastLink.PLATFORM, JSONObject().put("type", "STOP").put("sessionId", sessionId), 4000)
        }
        alive = false
        link.close(true)
    }

    /** Lets go of the television without stopping it: it goes on playing by itself. */
    fun drop() {
        alive = false
        link.close(false)
    }

    private fun media(what: String) {
        if (mediaSession < 0) refresh()
        if (mediaSession < 0) return
        link.ask(CastLink.NS_MEDIA, transportId, JSONObject().put("type", what).put("mediaSessionId", mediaSession), 4000)
    }

    /** Makes sure the app [id] is the one open on the television, and joins it. */
    private fun start(id: String): Boolean {
        if (!link.open) return false
        if (appId != id || transportId.isEmpty()) {
            // The change of app that follows is this session's own doing, not the television moving on.
            mine = ""
            mediaSession = -1
            playerState = ""
            screenId = ""
            // The television answers when the app is up (or says that it cannot open it).
            val answer = link.ask(CastLink.NS_RECEIVER, CastLink.PLATFORM, JSONObject().put("type", "LAUNCH").put("appId", id), 25000)
            val until = System.currentTimeMillis() + 5000
            while ((appId != id || transportId.isEmpty()) && System.currentTimeMillis() < until && link.open) Thread.sleep(150)
            if (appId != id || transportId.isEmpty()) {
                log("cast: app did not open ${answer?.optString("type") ?: "no answer"}")
                return false
            }
        }
        mine = id
        link.join(transportId)
        return true
    }

    private fun hear(namespace: String, data: JSONObject) {
        val type = data.optString("type")
        when {
            namespace == CastLink.NS_RECEIVER && type == "RECEIVER_STATUS" -> {
                val status = data.optJSONObject("status") ?: return
                status.optJSONObject("volume")?.let {
                    if (it.has("level")) volume = it.optDouble("level", volume)
                    muted = it.optBoolean("muted", false)
                }
                var app: JSONObject? = null
                val apps = status.optJSONArray("applications")
                if (apps != null) for (i in 0 until apps.length()) {
                    val a = apps.optJSONObject(i) ?: continue
                    if (!a.optBoolean("isIdleScreen", false)) {
                        app = a
                        break
                    }
                }
                val now = app?.optString("appId") ?: ""
                if (now != appId || (app?.optString("transportId") ?: "") != transportId) {
                    mediaSession = -1
                    if (now != appId) {
                        screenId = ""
                        contentId = ""
                    }
                }
                sessionId = app?.optString("sessionId") ?: ""
                transportId = app?.optString("transportId") ?: ""
                appId = now
                // What this session started is no longer there: stopped with the television's own remote,
                // or another phone sent something else.
                if (mine.isNotEmpty() && now != mine) {
                    mine = ""
                    playerState = ""
                    alive = false
                    log("cast: the television moved on")
                }
                onChange?.invoke()
            }
            namespace == CastLink.NS_MEDIA && type == "MEDIA_STATUS" -> {
                val list = data.optJSONArray("status")
                val s = if (list != null && list.length() > 0) list.optJSONObject(0) else null
                if (s == null) {
                    if (list != null) playerState = "IDLE"
                } else {
                    mediaSession = s.optInt("mediaSessionId", mediaSession)
                    playerState = s.optString("playerState", playerState)
                    position = s.optDouble("currentTime", position)
                    s.optJSONObject("media")?.let { m ->
                        m.optString("contentId").let { if (it.isNotEmpty()) contentId = it }
                        if (m.has("duration")) duration = m.optDouble("duration", 0.0).let { if (it.isNaN()) 0.0 else it }
                        m.optJSONObject("metadata")?.optString("title")?.let { if (it.isNotEmpty()) title = it }
                    }
                }
                onChange?.invoke()
            }
            namespace == CastLink.NS_YOUTUBE && type == "mdxSessionStatus" -> {
                val id = data.optJSONObject("data")?.optString("screenId") ?: ""
                if (id.isNotEmpty()) screenId = id
            }
        }
    }

    /**
     * YouTube's "lounge": the service YouTube's own apps use to tell a screen what to play. The screen
     * is known by the number the television gave on the Chromecast line; nothing here needs an account.
     */
    private object Lounge {
        private const val BASE = "https://www.youtube.com/api/lounge"

        fun play(s: CastSession, videoId: String, start: Int, list: String): Boolean {
            for (round in 0..1) {
                try {
                    if (s.loungeToken.isEmpty() || s.loungeFor != s.screenId) {
                        val answer = post("$BASE/pairing/get_lounge_token_batch", "screen_ids=" + enc(s.screenId), null)
                        s.loungeToken = JSONObject(answer.second).getJSONArray("screens").getJSONObject(0).getString("loungeToken")
                        s.loungeFor = s.screenId
                    }
                    val hello = "device=REMOTE_CONTROL&id=" + enc(remoteId) + "&name=" + enc("E.T Tube") +
                        "&mdx-version=3&pairing_type=cast&app=android-phone-13.14.55"
                    val bound = post("$BASE/bc/bind?RID=0&VER=8&CVER=1", hello, s.loungeToken)
                    val sid = Regex("\"c\",\"(.*?)\",\"").find(bound.second)?.groupValues?.get(1)
                    val gsession = Regex("\"S\",\"(.*?)\"]").find(bound.second)?.groupValues?.get(1)
                    if (bound.first == 200 && sid != null && gsession != null) {
                        val what = "req0__sc=setPlaylist&req0_videoId=" + enc(videoId) + "&req0_currentTime=" + start +
                            "&req0_currentIndex=-1&req0_listId=" + enc(list) + "&req0_audioOnly=false&count=1"
                        val sent = post("$BASE/bc/bind?SID=" + enc(sid) + "&gsessionid=" + enc(gsession) + "&RID=1&VER=8&CVER=1", what, s.loungeToken)
                        if (sent.first == 200) return true
                    }
                } catch (e: Exception) {
                }
                // An old pass may have run out: once more with a new one.
                s.loungeToken = ""
            }
            return false
        }

        /** The same made-up name for this phone every time, so the television does not list it twice. */
        private val remoteId: String by lazy {
            val r = SecureRandom()
            val letters = "abcdefghijklmnopqrstuvwxyz0123456789"
            (1..26).map { letters[r.nextInt(letters.length)] }.joinToString("")
        }

        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

        private fun post(url: String, body: String, token: String?): Pair<Int, String> {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.requestMethod = "POST"
                c.connectTimeout = 8000
                c.readTimeout = 10000
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                c.setRequestProperty("Origin", "https://www.youtube.com")
                if (token != null) c.setRequestProperty("X-YouTube-LoungeId-Token", token)
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = c.responseCode
                val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText() ?: ""
                return Pair(code, text)
            } finally {
                c.disconnect()
            }
        }
    }

    companion object {
        /** The television's own YouTube, and Chromecast's standard player. */
        const val YOUTUBE = "233637DE"
        const val PLAYER = "CC1AD845"
    }
}
