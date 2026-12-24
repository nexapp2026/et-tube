#!/usr/bin/env bash
# Runs on the CI emulator ("[cast-test]"): "send to the screen" on the phone's own screen (Elie, 25.12.2026).
#
# There is no television in the cloud, so one that is not there runs beside the cloud's phone
# (tools/cast-test/fake-tv.js): the phone finds it by itself, as it finds a real one at home. The phone's page is a
# small stand-in for a channel (site/test-cast.html), because a live channel on the cloud phone's own screen
# freezes that phone. Tried here: the strip, the list, the bar and its buttons, the next channel, the phone switched
# off and on again, the app closed and opened again, the television stopped or switched off, the owner's own stop,
# a channel the television refuses, full screen, the phone on its side, the car's screen (none of this there), and
# a real YouTube page. Every step waits for a line of the app's journal, or for what the television says it was told.
#
#   gh workflow run build.yml --ref <branch> -f test='[cast-test]'     builds and tests, publishes nothing
set -u
# The words on the screen are Hebrew: the helper that reads them must speak UTF-8 whatever the machine says.
export PYTHONUTF8=1 PYTHONIOENCODING=utf-8
PKG=com.nexapp.ettube
R=report
mkdir -p "$R"
FAILS=0
MARK=0
SOFT=""
PAGE="https://et-tube.pages.dev/test-cast.html"
SRC="https://et-tube.pages.dev/test-cast"
STRIP='^שלח למסך$'
TV='^Test TV$'
# A word of the app's own menu (the last such word on the screen: the page may have the same word in it).
MENU='last:^בית$'
STRIP_AT=""; TV_AT=""; STOP_AT=""; LAST_TAP=""

say() { echo "=== $*" | tee -a "$R/steps.txt"; }
note() { echo "$*" | tee -a "$R/steps.txt"; }
A() { timeout 25 adb "$@"; }
# The app's journal runs into a file here for as long as the test lasts.
LOG="$R/journal.txt"
: > "$LOG"
mark() { MARK=$(wc -l < "$LOG"); }
since() { tail -n +$((MARK + 1)) "$LOG" | tr -d '\r'; }
wait_for() { local end=$((SECONDS + $2)); until since | grep -qE "$1"; do alive; [ $SECONDS -ge $end ] && return 1; sleep 0.3; done; }
check() { # what it proves | the line to wait for | seconds
  if wait_for "$2" "$3"; then note "PASS $1"; else note "FAIL $1 (no line like: $2)"; FAILS=$((FAILS + 1)); fi
}
absent() { # what it proves | the line that must not be there
  if since | grep -qE "$2"; then note "FAIL $1 (found: $(since | grep -E "$2" | head -1 | cut -c1-120))"; FAILS=$((FAILS + 1)); else note "PASS $1"; fi
}
is() { # what it proves | value | wanted
  if [ "$2" = "$3" ]; then note "PASS $1"; else note "FAIL $1 (is '$2', wanted '$3')"; FAILS=$((FAILS + 1)); fi
}
# A frozen cloud phone keeps every question hanging: seen at once here, not after a quarter of an hour.
LAST_ALIVE=0
alive() {
  [ $((SECONDS - LAST_ALIVE)) -lt 8 ] && return 0
  if [ "$(timeout 15 adb shell echo here 2> /dev/null | tr -d '\r')" = here ]; then LAST_ALIVE=$SECONDS; return 0; fi
  [ -n "$SOFT" ] && return 1
  note "THE CLOUD PHONE DIED (not the app) after $FAILS failed checks: stopping"; exit 1
}

# The television that is not there: what it is doing, and what it was told so far.
fake() { curl -s -m 5 "http://127.0.0.1:8008/fake/state" | sed -n "s/^$1=//p"; }
remote() { curl -s -m 5 "http://127.0.0.1:8008/fake/$1" > /dev/null; note "    (the television: $1)"; }
tv() { # what it proves | which of the television's values | wanted | seconds to get there
  local end=$((SECONDS + ${4:-10})) v
  while :; do v=$(fake "$2"); [ "$v" = "$3" ] && break; [ $SECONDS -ge $end ] && break; sleep 0.5; done
  is "$1" "$v" "$3"
}

# The phone's own screen: its texts, and where they lie.
SEE() { python3 tools/cast-test/see.py "$@"; }
sees() { # what it proves | a text that must be on the screen | seconds to get there
  local end=$((SECONDS + ${3:-10})) out
  while :; do
    out=$(SEE texts 2> /dev/null)
    echo "$out" | grep -qE "$2" && { note "PASS $1"; return 0; }
    [ $SECONDS -ge $end ] && break
    sleep 0.7
  done
  note "FAIL $1 (not on the screen: $2)"; echo "$out" | head -40 | sed 's/^/    | /' >> "$R/steps.txt"; FAILS=$((FAILS + 1)); return 1
}
unseen() { # what it proves | a text that must not be on the screen | seconds to let it go
  local end=$((SECONDS + ${3:-8})) out rc
  while :; do
    out=$(SEE texts 2> /dev/null); rc=$?
    [ $rc -eq 0 ] && ! echo "$out" | grep -qE "$2" && { note "PASS $1"; return 0; }
    [ $SECONDS -ge $end ] && break
    sleep 0.7
  done
  if [ $rc -ne 0 ]; then note "FAIL $1 (the screen could not be read)"; else note "FAIL $1 (still on the screen: $2)"; fi
  FAILS=$((FAILS + 1)); return 1
}
tap() { # what is tapped | its text
  local i at
  for i in 1 2 3 4 5; do
    if at=$(SEE tap "$2" 2> /dev/null); then LAST_TAP="$at"; note "    tapped: $1 (at $at)"; return 0; fi
    sleep 1.2
  done
  note "FAIL tap: $1 (nothing on the screen like: $2)"; SEE texts 2> /dev/null | head -40 | sed 's/^/    | /' >> "$R/steps.txt"
  FAILS=$((FAILS + 1)); return 1
}
above() { # what it proves | the upper thing | the thing under it: the first ends where the second begins, or higher
  local b; b=$(SEE boxes "$2" "$3" 2> /dev/null | tr '\n' ' ')
  set -- "$1" $b
  if [ $# -ne 9 ]; then note "FAIL $1 (not both on the screen: $b)"; FAILS=$((FAILS + 1)); return; fi
  if [ "$5" -le "$7" ]; then note "PASS $1 (ends at $5, the other begins at $7)"; else note "FAIL $1 (ends at $5, the other begins at $7)"; FAILS=$((FAILS + 1)); fi
}
beside() { # what it proves | the thing on the left | the thing on its right: the first ends where the second begins
  local b; b=$(SEE boxes "$2" "$3" 2> /dev/null | tr '\n' ' ')
  set -- "$1" $b
  if [ $# -ne 9 ]; then note "FAIL $1 (not both on the screen: $b)"; FAILS=$((FAILS + 1)); return; fi
  if [ "$4" -le "$6" ]; then note "PASS $1 (ends at $4, the other begins at $6)"; else note "FAIL $1 (ends at $4, the other begins at $6)"; FAILS=$((FAILS + 1)); fi
}
page_above() { # what it proves | the thing the page must end above (the page must not run under it)
  local w t; w=$(SEE web 2> /dev/null); t=$(SEE boxes "$2" 2> /dev/null)
  set -- "$1" $w $t
  if [ $# -ne 9 ]; then note "FAIL $1 (the page or the thing is not on the screen: $w / $t)"; FAILS=$((FAILS + 1)); return; fi
  if [ "$5" -le "$7" ]; then note "PASS $1 (the page ends at $5, the other begins at $7)"; else note "FAIL $1 (the page ends at $5, the other begins at $7)"; FAILS=$((FAILS + 1)); fi
}
shot() { timeout 30 adb exec-out screencap -p > "$R/$1.png" 2> /dev/null || true; }
texts_to_report() { { echo "--- $1"; SEE texts 2> /dev/null; } >> "$R/screens.txt"; }
car_id() { A shell dumpsys display | grep -oE "mDisplayId=[0-9]+" | cut -d= -f2 | sort -n | tail -1 | tr -d '\r'; }
version() { A shell dumpsys package $PKG | grep -m1 versionName | tr -d '\r '; }
phone_volume() { A shell cmd media_session volume --stream 3 --get 2> /dev/null | grep -oE "volume is [0-9]+" | grep -oE "[0-9]+"; }
open_page() { # what it proves | address (nothing = the home page)
  mark
  if [ -n "${2:-}" ]; then A shell am start -n $PKG/.MainActivity -d "$2" > /dev/null 2>&1; else A shell am start -n $PKG/.MainActivity > /dev/null 2>&1; fi
  check "$1" "page finished" 40
}
# The strip, the list, the television: the three taps of the owner.
send() { # what is being tried
  mark
  tap "the strip" "$STRIP" || return 1
  [ -z "$STRIP_AT" ] && STRIP_AT="$LAST_TAP"
  check "$1: the list opens" "cast: list opened" 8
  sees "$1: the television is in the list" "$TV" 25 || return 1
}
choose() { # what is being tried
  wait_for "cast: search found" 25
  mark
  tap "the television in the list" "$TV" || return 1
  [ -z "$TV_AT" ] && TV_AT="$LAST_TAP"
  check "$1: the television is chosen" "cast: television chosen" 8
}

say "a phone, and beside it a television that is not there"
node tools/cast-test/fake-tv.js > "$R/television.txt" 2>&1 &
FAKE=$!
adb logcat -s ETTube:I > "$LOG" 2> /dev/null &
LOGGER=$!
adb logcat -s AndroidRuntime:E > "$R/crashes.txt" 2> /dev/null &
CRASHES=$!
trap 'kill $LOGGER $CRASHES $FAKE 2> /dev/null' EXIT
for i in $(seq 1 20); do [ "$(fake on)" = true ] && break; sleep 1; done
is "the television that is not there is up" "$(fake on)" true
A shell input keyevent 224; A shell wm dismiss-keyguard
# The system's own "you are in full screen" card would sit on top of the screen in that step.
A shell settings put secure immersive_mode_confirmations confirmed
# Nor its "this app isn't responding" about its own launcher (the first run of this test was blind because of it).
A shell settings put global hide_error_dialogs 1
# Not with ping: GitHub's machines do not let it out, and the wait always ran to its end (two minutes).
for i in $(seq 1 30); do A shell dumpsys connectivity 2> /dev/null | grep -q "&VALIDATED" && break; sleep 1; done
note "network after $SECONDS s; the phone's own addresses: $(A shell ip -4 -o addr 2> /dev/null | awk '{print $2 "=" $4}' | tr '\n' ' ')"
timeout 120 adb install -r ET-Tube.apk 2>&1 | tail -1 | tee -a "$R/steps.txt"
note "installed: $(version)"
A shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2> /dev/null

say "1. the home page: nothing to send, so no strip"
A shell am force-stop $PKG
open_page "the app opens on its home page"
sleep 4
absent "home page: no strip" "cast: strip shown"
unseen "home page: the words are not on the screen" "$STRIP" 3
sees "home page: the menu is there" '^בית$' 5
alive

say "2. a page with something to send: the strip, above the menu"
open_page "the page opens" "$PAGE"
check "the strip appears" "cast: strip shown" 20
sees "the words are on the screen" "$STRIP" 10
above "the strip lies above the menu" "$STRIP" "$MENU"
page_above "the page ends above the strip" "$STRIP"
check "the phone's own video plays" "js video play" 30
shot 1-strip; texts_to_report "1-strip"

say "3. the list, the television, and the bar"
if send "first time"; then
  check "the search ends with a television found" "cast: search found [1-9]" 25
  shot 2-list; texts_to_report "2-list"
  if choose "first time"; then
    check "the channel is sent" "cast: channel sent" 25
    check "the page is told: the phone goes silent" "cast page: on the television" 10
    check "the phone's own video stops" "js video pause" 10
    tv "the television plays" state PLAYING 10
    is "it plays what was open on the phone" "$(fake content)" "$SRC-1.m3u8"
    sees "the bar: the television's name" "$TV" 10
    sees "the bar: it says that it plays" '^מתנגן על המסך$' 10
    unseen "the strip gave its place to the bar" "$STRIP" 5
    above "the bar lies above the menu" '^הפסק$' "$MENU"
    page_above "the page ends above the bar" '^הפסק$'
    beside "as in the example he chose: the name on the right, stop on the left" '^הפסק$' "$TV"
    beside "and pause between them" '^השהה$' "$TV"
    shot 3-bar; texts_to_report "3-bar"
  fi
fi
alive

say "4. the bar's buttons, and the phone's own volume buttons"
tap "pause" '^השהה$' && tv "paused on the television" state PAUSED 8
sees "the bar says: paused" '^מושהה$' 8
shot 4-paused
tap "go on" '^המשך$' && tv "it plays again" state PLAYING 8
tap "louder" '^הגבר$' && tv "louder on the television" level 0.24 8
tap "quieter" '^הנמך$' && tv "quieter on the television" level 0.20 8
tap "quieter once more" '^הנמך$' && tv "and quieter still" level 0.16 8
BEFORE=$(phone_volume)
A shell input keyevent 24
tv "the phone's own volume button moves the television" level 0.20 8
is "and the phone's own volume stays where it was" "$(phone_volume)" "$BEFORE"
alive

say "5. another channel is opened on the phone: it goes to the television"
mark
tap "next channel, on the page" '^next channel$'
check "the next channel is sent" "cast: channel sent" 25
tv "the television is on the next channel" content "$SRC-2.m3u8" 10
is "the television was never stopped in between" "$(fake stops)" 0

say "6. the phone is switched off: the television goes on by itself"
mark
A shell input keyevent 26
check "the app lets go of the line without a word" "cast: app left the screen, television left playing" 20
sleep 20
is "20 seconds later the television still plays" "$(fake state)" PLAYING
is "nobody told it to stop" "$(fake stops)" 0
is "the phone did not say goodbye (that closes the player)" "$(fake goodbyes)" 0
is "the sleeping phone holds no line" "$(fake phones)" 0
mark
A shell input keyevent 224; A shell wm dismiss-keyguard
check "the phone is on again: the television is found again" "cast: found the television again" 30
sees "the bar is there again" "$TV" 10
sees "and it says that it plays" '^מתנגן על המסך$' 10
alive

say "7. another app in front, then back"
mark
A shell input keyevent 3
check "the line is let go" "cast: app left the screen, television left playing" 20
sleep 5
is "the television still plays" "$(fake state)" PLAYING
mark
A shell am start -n $PKG/.MainActivity > /dev/null 2>&1
check "back in front: the television is found again" "cast: found the television again" 30
tap "pause, after coming back" '^השהה$' && tv "the buttons work again" state PAUSED 8
tap "go on" '^המשך$' && tv "and play" state PLAYING 8

say "8. the app is closed altogether, then opened afresh"
A shell input keyevent 3; sleep 2
A shell am force-stop $PKG; sleep 2
is "the television plays on with the app closed" "$(fake state)" PLAYING
mark
A shell am start -n $PKG/.MainActivity > /dev/null 2>&1
check "the app opens" "page finished" 40
check "it finds the television it had left playing" "cast: found the television again" 30
sees "the bar is there, on the home page" "$TV" 10
above "the bar lies above the menu" '^הפסק$' "$MENU"
shot 5-fresh-start; texts_to_report "5-fresh-start"
alive

say "9. the television is stopped with its own remote"
mark
remote remote-stop
check "the app sees it" "cast: television gone" 20
unseen "the bar is gone" "$TV" 8
tv "no line is left open to the television" phones 0 10

say "10. sent again, then the owner's own stop: the phone carries on"
open_page "the page opens" "$PAGE"
check "the strip is offered again" "cast: strip shown" 20
if send "second time" && choose "second time"; then
  check "the channel is sent" "cast: channel sent" 25
  tv "the television plays" state PLAYING 10
  sees "the bar is there" '^הפסק$' 10
  mark
  tap "stop, on the bar" '^הפסק$' && STOP_AT="$LAST_TAP"
  check "stopped by the owner" "cast: stopped by the owner" 8
  tv "the television stopped" app "" 10
  check "the page is told to carry on, on the phone" "cast page: back on the phone" 10
  check "the phone's own video plays again" "js video play" 15
  sees "the strip is back" "$STRIP" 8
  unseen "the bar is gone" "$TV" 5
fi
alive

say "11. a channel that the television refuses"
if send "third time" && choose "third time"; then
  check "the channel is sent" "cast: channel sent" 25
  mark
  tap "a bad channel, on the page" '^bad channel$'
  check "the refusal is seen" "cast: channel refused LOAD_FAILED" 25
  sees "the bar stays, with nothing playing" '^מחובר$' 10
  shot 6-refused

  say "12. the television is switched off while the phone is on it"
  mark
  remote off
  check "the line falls, and the app looks for the television" "cast: line fell, television left playing" 30
  check "it gives up after a few tries" "cast: television not reached" 45
  unseen "the bar is gone" "$TV" 8
  check "the page is told it is over; the phone stays silent" "cast page: over, the phone stays silent" 10
  absent "the phone did not start playing by itself" "js video play"
  remote on
fi
alive

say "13. something that cannot be sent: no strip"
open_page "the page opens" "$PAGE"
sees "the strip is there" "$STRIP" 15
tap "nothing to send, on the page" '^nothing to send$'
unseen "the strip goes away" "$STRIP" 8
mark
tap "something to send, on the page" '^something to send$'
check "the strip comes back" "cast: strip shown" 10
sees "and it is on the screen" "$STRIP" 8

say "14. full screen: nothing of ours over the picture"
mark
tap "full screen, on the page" '^full screen$'
check "full screen" "full screen on" 10
unseen "the strip is hidden in full screen" "$STRIP" 8
shot 7-full-screen
mark
A shell input keyevent 4
check "out of full screen" "full screen off" 10
sees "the strip is back" "$STRIP" 8
alive

say "15. the phone on its side: the menu is on the side, the strip and the bar beside it"
mark
A shell settings put system accelerometer_rotation 0
A shell settings put system user_rotation 1
wait_for "config .*orientation=2" 10 || { A shell wm user-rotation lock 1 > /dev/null 2>&1; wait_for "config .*orientation=2" 10; }
if since | grep -qE "config .*orientation=2"; then
  sees "on its side: the strip is there" "$STRIP" 10
  beside "the strip ends where the side menu begins" "$STRIP" "$MENU"
  shot 8-side-strip; texts_to_report "8-side-strip"
  if send "on its side" && choose "on its side"; then
    check "the channel is sent" "cast: channel sent" 25
    sees "on its side: the bar is there" '^הפסק$' 10
    beside "the bar ends where the side menu begins" "$TV" "$MENU"
    shot 9-side-bar; texts_to_report "9-side-bar"
    mark
    tap "stop, on the bar" '^הפסק$'
    check "stopped by the owner" "cast: stopped by the owner" 8
    tv "the television stopped" app "" 10
  fi
else
  note "    (the cloud phone could not be turned on its side: not tried)"
fi
mark
A shell settings put system user_rotation 0
A shell wm user-rotation lock 0 > /dev/null 2>&1
wait_for "config .*orientation=1" 10
sleep 2
alive

say "16. the car's screen: none of this"
A shell settings put global overlay_display_devices 1920x720/160
sleep 4
CAR=$(car_id)
note "car screen: $CAR"
mark
A shell am start --display "$CAR" -f 0x10008000 -n $PKG/.MainActivity -d "$PAGE" > /dev/null 2>&1
check "the page opens in the car" "onCreate display=$CAR" 25
check "and is loaded" "page finished" 40
check "its video plays there" "js video play" 40
sleep 6
absent "in the car: no strip" "cast: strip shown"
absent "in the car: no television is looked for" "cast: (found|television|list|search)"
A shell settings put global overlay_display_devices null
sleep 4
alive

# Last, because YouTube's own page is the one thing here that could freeze the cloud's phone.
say "17. a real YouTube page: the strip, and the video handed to YouTube's own service"
SOFT=yes
A shell am force-stop $PKG
A shell input keyevent 224; A shell wm dismiss-keyguard
mark
A shell am start -n $PKG/.MainActivity -d "https://m.youtube.com/watch?v=aqz-KE-bpKQ" > /dev/null 2>&1
check "YouTube: a video page offers the strip" "cast: strip shown" 60
sleep 6
shot 10-youtube
YT_PLAYED=""; since | grep -q "js video play" && YT_PLAYED=yes
if [ -n "$STRIP_AT" ] && [ -n "$TV_AT" ]; then
  # The same places as on the first page: reading YouTube's own page can take long while its video plays.
  mark
  A shell input tap $STRIP_AT
  check "YouTube: the list opens" "cast: list opened" 10
  check "YouTube: the television is found" "cast: search found [1-9]" 25
  shot 11-youtube-list
  mark
  A shell input tap $TV_AT
  check "YouTube: the television is chosen" "cast: television chosen" 10
  check "YouTube: the video is handed over, and YouTube's service takes it" "cast: youtube sent" 45
  tv "the television opened its own YouTube" app 233637DE 10
  if [ -n "$YT_PLAYED" ]; then check "YouTube: the phone's own video stops" "js video pause" 15
  else note "    (YouTube's video never started on the cloud's phone: its stopping is not tried)"; fi
  sleep 3
  shot 12-youtube-bar
  if [ -n "$STOP_AT" ]; then
    mark
    A shell input tap $STOP_AT
    check "YouTube: stopped by the owner" "cast: stopped by the owner" 10
    tv "the television closed its YouTube" app "" 10
  fi
fi

kill $CRASHES 2> /dev/null
{ grep -E "FATAL EXCEPTION|Process: $PKG" -A 12 "$R/crashes.txt" | head -80; } > "$R/problems.txt" 2> /dev/null || true
grep -E "cast: (fault|let go after a fault)" "$LOG" | head -20 >> "$R/problems.txt"
if [ -s "$R/problems.txt" ]; then note "FAIL the app fell, or a fault was caught:"; head -30 "$R/problems.txt" | tee -a "$R/steps.txt"; FAILS=$((FAILS + 1)); else note "PASS the app never fell, and no fault was caught"; fi
curl -s -m 5 "http://127.0.0.1:8008/fake/state" > "$R/television-state.txt"
say "done in $((SECONDS / 60)) min $((SECONDS % 60)) s: $([ $FAILS -eq 0 ] && echo ALL GOOD || echo "$FAILS FAILED")"
[ $FAILS -eq 0 ]
