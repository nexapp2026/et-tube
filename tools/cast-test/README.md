"Send to the screen", tried without the phone in hand. Three places, from the cheapest to the dearest.

## 1. On the PC, against a real television of the house (free)

The part of the app that talks to a television (`CastEngine.kt`) has nothing of Android in it, so the very same
code is compiled here and run against a real television. The television needs Chromecast built in and must be on;
nothing is installed on it. Its address is the one it has on the home network.

Once: the Kotlin compiler and two small libraries in `~/bin/android-check` (`kotlinc-unzip/kotlinc` = Kotlin
2.0.21, `json.jar` = org.json; for `tools/compile-check.sh` also `platform/android.jar` and `webkit/classes.jar`).
Java 8 is enough.

- `bash build.sh` - compiles the app's engine with this test. Run it again after every change of `CastEngine.kt`.
- `bash run.sh find <this computer's address>` - looks for the televisions as the phone does.
- `bash run.sh run <tv> <youtube id> <channel address> [second youtube id]` - the whole round: a video from a given
  second, pause, play, a jump, another video, a channel, the phone lets go and takes over again, back to YouTube,
  the volume, stop. About a minute and a half; the television shows it all, so not while somebody watches it.
- `bash run.sh yt <tv> <youtube id> <second> [list]` - one video, alone or inside a playlist, then stopped.
- `bash run.sh channel <tv> <channel address> [seconds]` - one channel, then stopped.
- `bash gone.sh <tv> <youtube id> <channel address> [seconds alone]` - "I turn the phone off and it goes on": a
  video and a channel are sent, the phone disappears (once killed on the spot, once silent with its line left
  open, as a phone asleep in a pocket), and after the given time the television must still be playing the same
  thing, further on. The television is made silent for this one and gets its sound back at the end of each round.

A picture taken from the television (`screencap`) is black while it plays: the signs that it really plays are
`getprop sys.video.fullscreen` = true and `dumpsys media_session` with state=3 and a time that moves.

## 2. On the PC, the pages (free)

- `node page.js [live|tube|stand|music]` - the part that lives in the pages, in Edge, with no television: what the
  page answers to "what is on now?", that it tells the app when there is something to send (the strip), that the
  phone goes silent when a television takes over, that what is opened next is handed to the app, that the phone
  carries on when the owner stops, and that it never starts playing by itself when it ends in any other way. The
  channels page is the one in `site/`, not the published one. `stand` is the small page the cloud's test uses
  instead of a channel (`site/test-cast.html`): it must answer the app as the channels page does.
  As in the app, every frame inside a page runs the script and talks into the same ear: a frame must never take
  the strip away (that fault was found here, before it reached a phone).

## 3. In the cloud, the phone's own screens (GitHub minutes: one planned run, not a habit)

The strip, the list of televisions and the bar exist only on a phone. `tools/cast-phone-test.sh` runs them on the
cloud's phone: `gh workflow run build.yml --ref <branch> -f test='[cast-test]'` builds and tests, and publishes
nothing. About ten minutes.

- There is no television in the cloud, so `fake-tv.js` stands beside the cloud's phone: a television that is not
  there. It answers on the Chromecast line as the house's televisions were seen to answer (it plays on when the
  phone lets go without a word, closes its player when the phone says goodbye or stops it), and it can be told to
  behave as if stopped with its own remote, or switched off (`/fake/remote-stop`, `/fake/off`, `/fake/state`...).
  The phone finds it by itself, the way it finds a real one. To try the app's engine against it on the PC:
  `node fake-tv.js`, then `bash run.sh channel 127.0.0.1 <any address>`.
- Its YouTube is only a door: it gives a screen number, and YouTube's own service takes a video for any number.
  So the cloud's phone does make the real calls to YouTube's service, with nothing behind them.
- `see.py` reads the phone's screen for the test (the texts, where they lie, a tap on a text).
- The page on the phone is `site/test-cast.html`, not a real channel: a live channel on the cloud phone's own
  screen freezes that phone.

Every line ends in `ok` / `BAD` (or `PASS` / `FAIL`), and the last line is `ALL GOOD` or the number of fails.

What none of this can see: the owner's own phone on his own Wi-Fi. A first try at home, on each television, is the
last check (the journal's `cast:` lines tell what happened).
