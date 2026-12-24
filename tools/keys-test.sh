#!/usr/bin/env bash
# Runs on the CI emulator ("[keys-test]"): the steering wheel buttons when the app was already open on
# the phone before it was opened in the car (Elie, 24.12.2026: not one button answered).
#
# The same steps with two apps: the published one first (the fault has to show there, or these steps
# prove nothing), then the new one. Nothing sleeps longer than it has to: every step waits for a line
# of the app's own journal. About five minutes.
#
#   gh workflow run build.yml --ref <branch> -f test='[keys-test]'     builds and tests, publishes nothing
set -u
PKG=com.nexapp.ettube
R=report
mkdir -p "$R"
FAILS=0
MARK=0
CHANNEL="https://et-tube.pages.dev/live.html?play=Euronews"
# On the phone's own screen a small test video is used: a live channel there freezes the cloud phone
# itself (seen again and again since 1.0.87, also before any change of the buttons).
CLIP="https://et-tube.pages.dev/test-sound.html"

say() { echo "=== $*" | tee -a "$R/steps.txt"; }
note() { echo "$*" | tee -a "$R/steps.txt"; }
A() { timeout 25 adb "$@"; }
# The app's journal runs into a file here for as long as the test lasts. (Asking the phone for its
# whole log every second made the first run of this test three times slower than its steps.)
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
soon() { # what it proves | command | wanted: asked again for ten seconds
  local i v; for i in $(seq 1 10); do v=$($2); [ "$v" = "$3" ] && break; sleep 1; done; is "$1" "$v" "$3"
}
# A frozen cloud phone keeps every question hanging: seen at once here, not after a quarter of an hour.
LAST_ALIVE=0
alive() {
  [ $((SECONDS - LAST_ALIVE)) -lt 8 ] && return 0
  if [ "$(timeout 15 adb shell echo here 2> /dev/null | tr -d '\r')" = here ]; then LAST_ALIVE=$SECONDS; return 0; fi
  note "THE CLOUD PHONE DIED (not the app) after $FAILS failed checks: stopping"; exit 1
}
# The system gives the buttons to the app whose sound it heard last. Pressed a moment too early on a
# slow cloud phone, a button reaches nobody, and that says nothing about the app: so wait for it.
ours() {
  local end=$((SECONDS + 12))
  until A shell dumpsys media_session 2> /dev/null | grep -q "Media button session is $PKG"; do
    [ $SECONDS -ge $end ] && { note "    (the system does not give the buttons to our app)"; return; }; sleep 0.5
  done
}
# A button of the steering wheel or of a headset, the way the system hands it over.
key() { ours; mark; A shell cmd media_session dispatch "$1" > /dev/null 2>&1; }
car_id() { A shell dumpsys display | grep -oE "mDisplayId=[0-9]+" | cut -d= -f2 | sort -n | tail -1 | tr -d '\r'; }
service() { A shell dumpsys activity services $PKG | grep -q "ServiceRecord.*PlaybackService" && echo on || echo off; }
source_on() { A shell dumpsys package $PKG | grep -A6 "enabledComponents" | grep -q "CarMediaService" && echo on || echo off; }
dim_open() { A shell dumpsys activity activities | grep -qE "\* Hist.*DimActivity" && echo on || echo off; }
version() { A shell dumpsys package $PKG | grep -m1 versionName | tr -d '\r '; }
put() { timeout 120 adb install -r "$1" 2>&1 | tail -1 | tee -a "$R/steps.txt"; note "installed: $(version)"; }
# Android Auto starts the app afresh on its own screen; the screen that was open on the phone is then
# closed (seen in Elie's journal: onCreate in the car, and only after it onStop + onDestroy on the phone).
open_on() { A shell am start --display "$1" -f 0x10008000 -n $PKG/.MainActivity -d "${2:-$CHANNEL}" > /dev/null 2>&1; }
open_phone_then_car() {
  A shell am force-stop $PKG; mark
  A shell am start -n $PKG/.MainActivity > /dev/null 2>&1
  check "$1: opened on the phone" "page finished" 40
  mark; open_on "$CAR"
  check "$1: then opened in the car, the phone's screen is closed after it" "onDestroy finishing=true" 25
  # Only this order is the situation of the real car.
  since | grep -nE "onCreate display=$CAR|onStop display=0|onDestroy" | sed 's/^/    /' | tee -a "$R/steps.txt"
  local made gone
  made=$(since | grep -nE "onCreate display=$CAR" | head -1 | cut -d: -f1); gone=$(since | grep -nE "onDestroy" | head -1 | cut -d: -f1)
  is "$1: same order as in the real car (new screen first, old one closed after)" "$([ -n "$made" ] && [ -n "$gone" ] && [ "$made" -lt "$gone" ] && echo yes || echo no)" yes
  check "$1: the channel plays in the car" "js video play" 60
}

say "a phone and a second screen that stands in for the car"
adb logcat -s ETTube:I > "$LOG" 2> /dev/null &
LOGGER=$!
trap 'kill $LOGGER 2> /dev/null' EXIT
A shell settings put global overlay_display_devices 1920x720/160
sleep 4
CAR=$(car_id)
note "car screen: $CAR"
# Not with ping: GitHub's machines do not let it out, and the wait always ran to its end (two minutes).
for i in $(seq 1 30); do A shell dumpsys connectivity 2> /dev/null | grep -q "&VALIDATED" && break; sleep 1; done
note "network after $SECONDS s"

PUBLISHED=$(curl -s -m 20 https://et-tube.pages.dev/version.json | grep -oE '"build": *[0-9]+' | grep -oE '[0-9]+')
if [ "${PUBLISHED:-0}" -ge 1 ] && [ "$PUBLISHED" -le 101 ]; then
  say "1. the published app ($PUBLISHED): the fault must show"
  curl -sSL -m 60 -o old.apk https://et-tube.pages.dev/ET-Tube.apk
  put old.apk
  A shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null
  open_phone_then_car old
  key next
  check "old: the button is lost (the fault of the real car, reproduced)" "media key next: no screen open" 8
  is "old: the closed screen switched the music source off too" "$(source_on)" off
  alive
else
  say "1. skipped: the published app (${PUBLISHED:-?}) already has the repair of 1.0.102 and later"
fi

say "2. the new app, the same steps"
put ET-Tube.apk
A shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null
open_phone_then_car new
absent "new: the closed screen left the music source alone" "car music source off"
soon "new: the music source is on" source_on on
check "new: the black screen is on the phone" "dim onCreate" 15
for k in next previous; do
  key $k
  check "new: $k arrives" "media key (next|prev)$" 8
  check "new: $k changes the channel" "card: a new title" 15
  absent "new: $k is not lost" "no screen open"
done
check "new: back on the first channel, and it plays" "js video play" 60
key pause; check "new: pause" "js video pause" 10
key play; check "new: play" "js video play" 20
alive

say "3. another app on the car's screen (the navigation): the sound and the buttons go on"
mark
A shell am start --display "$CAR" -n com.android.settings/.Settings > /dev/null 2>&1
check "the sound stays on" "left the screen: sound stays on" 15
soon "the sound service is on" service on
key next
check "next in the background" "media key next$" 8
check "next in the background changes the channel" "card: a new title" 15
mark
A shell am start --display "$CAR" -n $PKG/.MainActivity > /dev/null 2>&1
check "back on the car's screen" "onStart display=$CAR" 15
key previous
check "previous after coming back" "media key prev$" 8
absent "previous is not lost" "no screen open"
alive

say "4. the other way round: opened on the phone while it is in the car"
mark; open_on 0 "$CLIP"
check "the car's screen is closed after the new one" "onDestroy finishing=true" 25
check "the video plays on the phone" "js video play" 40
soon "no music source for the car any more" source_on off
soon "the black screen is gone from the phone" dim_open off
soon "the sound service is on" service on
key pause; check "pause on the phone" "js video pause" 10
key play; check "play on the phone" "js video play" 20
key next; check "next arrives on the phone" "media key next$" 8
absent "next on the phone is not lost" "no screen open"

say "5. and in the car once more, then the car is disconnected"
mark; open_on "$CAR"
check "the phone's screen is closed after the new one" "onDestroy finishing=true" 25
check "the black screen is back on the phone" "dim onCreate" 15
check "the channel plays in the car" "js video play" 60
soon "the sound service is on" service on
soon "the music source is on again" source_on on
key next
check "next in the car" "media key next$" 8
check "next in the car changes the channel" "card: a new title" 15
mark
A shell settings put global overlay_display_devices null
check "car gone: the sound is off" "sound off" 20
soon "car gone: the sound service is off" service off
alive

say "6. straight in the car, nothing open on the phone (the way that always worked)"
A shell am force-stop $PKG
A shell settings put global overlay_display_devices 1920x720/160
sleep 4
CAR=$(car_id)
mark; open_on "$CAR"
check "the channel plays in the car" "js video play" 60
key next
check "next in the car" "media key next$" 8
check "next in the car changes the channel" "card: a new title" 15

A logcat -d -t 4000 2>/dev/null | grep -iE "AndroidRuntime|FATAL EXCEPTION|ettube.*(denied|not allowed|SecurityException)" | tail -60 > "$R/problems.txt" || true
[ -s "$R/problems.txt" ] && { note "problems:"; head -20 "$R/problems.txt" | tee -a "$R/steps.txt"; }
say "done in $((SECONDS / 60)) min $((SECONDS % 60)) s: $([ $FAILS -eq 0 ] && echo ALL GOOD || echo "$FAILS FAILED")"
[ $FAILS -eq 0 ]
