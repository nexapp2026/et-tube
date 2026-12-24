import com.nexapp.ettube.CastFinder
import com.nexapp.ettube.CastSession
import com.nexapp.ettube.CastTv

/*
 * Runs the app's own "send to the screen" code from the PC against a real television of the house.
 * See README.md here. Every line is what the phone would do; "ok" / "BAD" are counted at the end.
 */
var bad = 0
fun check(what: String, ok: Boolean, more: String = "") {
    if (!ok) bad++
    println((if (ok) "ok   " else "BAD  ") + what + (if (more.isEmpty()) "" else "  ($more)"))
}

fun show(s: CastSession, label: String) =
    println("     $label: app=${s.appId} state=${s.playerState} at=${"%.1f".format(s.position)}s of ${"%.0f".format(s.duration)}s volume=${"%.2f".format(s.volume)} alive=${s.alive}")

/** Asks the television again and again until [done], or the time is up. */
fun waitFor(s: CastSession, seconds: Int, done: () -> Boolean): Boolean {
    val until = System.currentTimeMillis() + seconds * 1000L
    while (System.currentTimeMillis() < until) {
        s.refresh()
        if (done()) return true
        Thread.sleep(700)
    }
    return done()
}

/** The "phone" comes back after [alone] seconds: is the television still on what was sent, and did it move on by itself? */
fun still(tv: CastTv, yt: Boolean, what: String, left: Double, alone: Double, loud: Double, log: (String) -> Unit) {
    val s = CastSession(tv, log)
    check("line open again", s.open())
    check("the television is still on it", s.appId == (if (yt) CastSession.YOUTUBE else CastSession.PLAYER), "app ${s.appId}")
    check("taken over again", s.join())
    check("still playing", waitFor(s, 10) { s.playerState == "PLAYING" }, s.playerState)
    check("the same " + (if (yt) "video" else "channel"), s.contentId == what, s.contentId.take(90))
    check("it went on by itself all that time", s.position > left + alone * 0.7, "was at ${"%.0f".format(left)}s, alone for ${"%.0f".format(alone)}s, now at ${"%.0f".format(s.position)}s")
    val p1 = s.position
    Thread.sleep(4000); s.refresh()
    check("and it still moves", s.position > p1 + 2, "$p1 -> ${s.position}")
    show(s, "found again")
    s.stopOnTv()
    Thread.sleep(2500)
    val last = CastSession(tv, log)
    if (last.open()) {
        // A hair under the wanted level: this television rounds up, and would end one notch louder each time.
        if (loud > 0) last.louder(loud - 0.005 - last.volume)
        Thread.sleep(600)
        println("     sound given back: ${"%.2f".format(last.volume)}")
        check("nothing of ours left on the television", !last.busy(), last.appId)
        last.drop()
    }
}

fun main(args: Array<String>) {
    val log = { s: String -> println("     [journal] $s") }
    val what = args.getOrNull(0) ?: "help"
    if (what == "find") {
        val t0 = System.currentTimeMillis()
        val got = java.util.Collections.synchronizedList(ArrayList<CastTv>())
        CastFinder.find(args[1], emptyList()) {
            got.add(it)
            println("     found \"${it.name}\" at ${it.host} after ${System.currentTimeMillis() - t0} ms")
        }
        println("     search over after ${System.currentTimeMillis() - t0} ms")
        check("at least one television found", got.isNotEmpty(), "${got.size}")
        check("no television listed twice", got.map { it.host }.distinct().size == got.size)
    } else if (what == "run") {
        // run <tv address> <youtube id> <channel address> [second youtube id]
        val tv = CastTv(CastFinder.nameOf(args[1]) ?: "?", args[1])
        check("the television gives its name", tv.name != "?", tv.name)
        val s = CastSession(tv, log)
        check("line open", s.open())
        show(s, "at start")

        var t0 = System.currentTimeMillis()
        check("youtube video sent", s.youtube(args[2], 40, ""), "${System.currentTimeMillis() - t0} ms")
        check("it plays", waitFor(s, 30) { s.playerState == "PLAYING" }, "${System.currentTimeMillis() - t0} ms after the tap")
        check("it started near second 40", s.position in 38.0..70.0, "at ${s.position}")
        show(s, "youtube")
        val p1 = s.position
        Thread.sleep(4000); s.refresh()
        check("the time moves on", s.position > p1 + 2, "${p1} -> ${s.position}")

        s.pause()
        check("pause", waitFor(s, 6) { s.playerState == "PAUSED" }, s.playerState)
        s.play()
        check("play again", waitFor(s, 8) { s.playerState == "PLAYING" }, s.playerState)
        s.seek(200.0)
        check("jump to 3:20", waitFor(s, 12) { s.position in 198.0..230.0 && s.playerState == "PLAYING" }, "at ${s.position} ${s.playerState}")

        if (args.size > 4) {
            t0 = System.currentTimeMillis()
            check("another youtube video while one plays", s.youtube(args[4], 0, ""), "${System.currentTimeMillis() - t0} ms")
            check("the new one plays from its start", waitFor(s, 25) { s.playerState == "PLAYING" && s.position < 60 }, "at ${s.position}")
            show(s, "second video")
        }

        t0 = System.currentTimeMillis()
        check("channel sent", s.stream(args[3], "Test", ""), "${System.currentTimeMillis() - t0} ms")
        check("the channel plays", waitFor(s, 30) { s.playerState == "PLAYING" && s.appId == CastSession.PLAYER }, "${System.currentTimeMillis() - t0} ms after the tap")
        show(s, "channel")
        s.pause()
        check("channel pause", waitFor(s, 6) { s.playerState == "PAUSED" }, s.playerState)
        s.play()
        check("channel play again", waitFor(s, 10) { s.playerState == "PLAYING" }, s.playerState)

        // The phone lets go (the app was closed): the television must go on by itself.
        s.drop()
        Thread.sleep(6000)
        val again = CastSession(tv, log)
        check("line open again", again.open())
        check("still the channel on the television after the phone let go", again.appId == CastSession.PLAYER, again.appId)
        check("taken over again", again.join())
        check("and still playing", waitFor(again, 8) { again.playerState == "PLAYING" }, again.playerState)

        t0 = System.currentTimeMillis()
        check("back to youtube from a channel", again.youtube(args[2], 0, ""), "${System.currentTimeMillis() - t0} ms")
        check("it plays", waitFor(again, 30) { again.playerState == "PLAYING" && again.appId == CastSession.YOUTUBE }, again.playerState)

        val v0 = again.volume
        again.louder(0.03)
        Thread.sleep(800)
        check("volume up one notch", again.volume > v0 + 0.01, "$v0 -> ${again.volume}")
        again.louder(-0.03)
        Thread.sleep(800)
        check("volume back", Math.abs(again.volume - v0) < 0.011, "${again.volume}")

        again.stopOnTv()
        Thread.sleep(3000)
        val last = CastSession(tv, log)
        check("line open a last time", last.open())
        check("nothing of ours left on the television", !last.busy(), last.appId)
        last.drop()
    } else if (what == "yt") {
        // yt <tv address> <youtube id> <start second> [list]   one video, perhaps inside a list, then the television is stopped
        val s = CastSession(CastTv(CastFinder.nameOf(args[1]) ?: "?", args[1]), log)
        check("line open", s.open())
        val t0 = System.currentTimeMillis()
        check("video sent" + (if (args.size > 4) " with its list" else ""), s.youtube(args[2], args[3].toInt(), args.getOrNull(4) ?: ""), "${System.currentTimeMillis() - t0} ms")
        check("it plays", waitFor(s, 30) { s.playerState == "PLAYING" }, "${System.currentTimeMillis() - t0} ms after the tap, state ${s.playerState}")
        show(s, "now")
        println("     title on the television: ${s.title.take(50)}")
        s.stopOnTv()
    } else if (what == "channel") {
        // channel <tv address> <channel address> [seconds to leave it on]
        val s = CastSession(CastTv(CastFinder.nameOf(args[1]) ?: "?", args[1]), log)
        check("line open", s.open())
        val t0 = System.currentTimeMillis()
        check("channel sent", s.stream(args[2], "Test", ""), "${System.currentTimeMillis() - t0} ms")
        check("it plays", waitFor(s, 35) { s.playerState == "PLAYING" }, "${System.currentTimeMillis() - t0} ms after the tap, state ${s.playerState}")
        val p1 = s.position
        Thread.sleep(5000); s.refresh()
        check("the picture moves on", s.position > p1 + 2, "$p1 -> ${s.position}")
        Thread.sleep((args.getOrNull(3)?.toLong() ?: 0) * 1000)
        s.stopOnTv()
    } else if (what == "vanish" || what == "asleep") {
        // vanish <tv> yt|channel <video id or channel address>            sends, then this "phone" dies at once, without a word
        // asleep <tv> yt|channel <video id or channel address> <seconds>  sends, then falls silent with its line left open (a
        //                                                                phone that went to sleep), and looks again afterwards
        // The television is made silent first (these are run at night); "still" gives the sound back.
        val tv = CastTv(CastFinder.nameOf(args[1]) ?: "?", args[1])
        val yt = args[2] == "yt"
        val s = CastSession(tv, log)
        check("line open", s.open())
        val loud = s.volume
        s.louder(-1.0)
        val t0 = System.currentTimeMillis()
        check("sent", if (yt) s.youtube(args[3], 30, "") else s.stream(args[3], "Test", ""), "${System.currentTimeMillis() - t0} ms")
        check("it plays", waitFor(s, 35) { s.playerState == "PLAYING" && s.position > 0 }, "${System.currentTimeMillis() - t0} ms after the tap, state ${s.playerState}")
        Thread.sleep(3000); s.refresh()
        show(s, "before leaving")
        println("LEFT at=${"%.1f".format(java.util.Locale.ROOT, s.position)} loud=${"%.2f".format(java.util.Locale.ROOT, loud)} content=${s.contentId}")
        if (what == "vanish") Runtime.getRuntime().halt(if (bad == 0) 0 else 1)
        // Asleep: nothing more is said on the line and nothing the television says is answered, yet it is not closed.
        @Suppress("DEPRECATION")
        for (t in Thread.getAllStackTraces().keys) if (t.name.startsWith("ettube-cast-")) t.suspend()
        val left = s.position
        val secs = args[4].toLong()
        println("     silent for $secs seconds...")
        Thread.sleep(secs * 1000)
        still(tv, yt, args[3], left, secs.toDouble(), loud, log)
    } else if (what == "still") {
        // still <tv> yt|channel <video id or channel address> <second it was at> <seconds alone> <volume to give back>
        // Is the television still playing it, by itself? Then it is stopped and its sound given back.
        val tv = CastTv(CastFinder.nameOf(args[1]) ?: "?", args[1])
        still(tv, args[2] == "yt", args[3], args[4].toDouble(), args[5].toDouble(), args[6].toDouble(), log)
    } else {
        println("find <this computer's address> | run <tv address> <youtube id> <channel address> [second youtube id] | yt <tv> <id> <second> [list] | channel <tv> <address> [seconds]")
    }
    println(if (bad == 0) "ALL GOOD" else "$bad BAD")
    System.exit(if (bad == 0) 0 else 1)
}
