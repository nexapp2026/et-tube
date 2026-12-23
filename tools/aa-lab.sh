#!/usr/bin/env bash
# Lab notes from a real Android Auto on the emulator (a throwaway phone: it is deleted when the run
# ends). Elie approved on 13.12.2026: Android Auto installed from APKPure there, and the first-run
# questions answered automatically. Everything seen goes into ./lab.
set -u
STAGE="${1:-connect}"
L=lab
mkdir -p "$L"
GH=com.google.android.projection.gearhead
say() { echo "=== $*"; }
# The cloud phone itself sometimes dies. Then nothing more can be learnt: stop at once, do not wait.
alive_or_stop() { [ -n "$STAGE_TEST" ] || return 0; adb get-state 2>/dev/null | grep -q device && return 0; sleep 20; adb get-state 2>/dev/null | grep -q device && return 0; echo "=== THE CLOUD PHONE DIED (not the app): stopping here" | tee -a "$L/steps.txt"; pkill desktop-head-un || true; pkill Xvfb || true; exit 0; }
UI() { python3 tools/ui.py "$@"; }
# The usual first-run questions: answer whichever is on screen, a few rounds.
answer() {
  local i
  for i in $(seq 1 "${1:-6}"); do
    UI tap '^(accept|i agree|agree|continue|next|allow|while using the app|ok|got it|turn on|done|yes|start|confirm|allow all the time|only this time)$' || break
    sleep 2.5
  done
}
# Tap on the car screen: x y are in car-screen pixels (the head unit window sits inside the virtual desktop).
car_tap() {
  local g; g=$(DISPLAY=:99 xwininfo -root -tree 2>/dev/null | grep "Desktop Head Unit" | grep -oE "[0-9]+x[0-9]+\+[0-9]+\+[0-9]+" | head -1)
  [ -z "$g" ] && { echo "no car window"; return 1; }
  local ox oy; ox=$(echo "$g" | cut -d+ -f2); oy=$(echo "$g" | cut -d+ -f3)
  DISPLAY=:99 xdotool mousemove $((ox+$1)) $((oy+$2)) click 1
  echo "car tap $1 $2 (window $g)"
}
desk() { DISPLAY=:99 import -window root "$L/$1.png" 2>/dev/null || true; }
# A slow emulated phone often shows "isn't responding": tell it to wait, as a person would.
settle() { local i; for i in 1 2 3; do UI tap '^wait$' >/dev/null && sleep 6 || break; done; }

exec > >(tee -a "$L/steps.txt") 2>&1

say "android $(adb shell getprop ro.build.version.release | tr -d '\r') api $(adb shell getprop ro.build.version.sdk | tr -d '\r')"

say "install the newest Android Auto over the built-in stub (Android only accepts Google's own signature there)"
echo "phone processors: $(adb shell getprop ro.product.cpu.abilist | tr -d '\r')"
rm -rf /tmp/aa && mkdir -p /tmp/aa
curl -s -L -A "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/131 Mobile Safari/537.36" -o /tmp/aa/aa.xapk "https://d.apkpure.com/b/XAPK/$GH?version=latest"
( cd /tmp/aa && unzip -q -o aa.xapk && ls -la *.apk && grep -oE '"version_name":"[^"]*"' manifest.json )
adb install-multiple -r /tmp/aa/*.apk 2>&1 | tail -2
adb shell dumpsys package $GH | grep -E "versionName|codePath" | head -4

say "our app"
adb install -r ET-Tube.apk 2>&1 | tail -1

if [ "$STAGE" = music2 ] || [ "$STAGE" = music4 ]; then
  say "before the car is connected, the test says: the car moves. So the app is already a music source when Android Auto starts"
  adb shell am start -n com.nexapp.ettube/.MainActivity --es ettube_drive on --es ettube_music "https://et-tube.pages.dev/test-sound.html" 2>&1 | tail -1
  sleep 10; answer 2; sleep 2
  adb shell dumpsys package com.nexapp.ettube | grep -A2 -E "enabledComponents" | tr -d '\r' | tr '\n' ' '; echo
  adb shell input keyevent KEYCODE_HOME; sleep 2
  adb shell am force-stop com.nexapp.ettube
fi
say "open Android Auto's settings"
COMP=$(adb shell cmd package query-activities --brief -a com.android.settings.action.IA_SETTINGS 2>/dev/null | grep "$GH/" | head -1 | tr -d '\r ')
[ -z "$COMP" ] && COMP=$(adb shell cmd package query-activities --brief -a com.android.settings.action.SETTINGS 2>/dev/null | grep "$GH/" | head -1 | tr -d '\r ')
echo "settings entry: $COMP"
settle
adb shell am start -n "$COMP" 2>&1 | tail -1
sleep 10; settle; UI dump p1-settings
answer 6
sleep 3; settle; UI dump p2-after-answers
adb shell dumpsys activity activities | grep -E "topResumedActivity" | head -2

say "developer mode: ten taps on the version line"
if UI scrolltap '^version' 10; then
  for i in $(seq 1 11); do UI tap '^version' >/dev/null; sleep 0.25; done
  sleep 2; UI dump p3-after-version-taps
  answer 2
fi
sleep 2; UI dump p4-dev-on

say "developer settings: unknown sources"
UI tap 'more options' ; sleep 2; UI dump p5-menu
UI tap 'developer settings'; sleep 3; UI dump p6-dev-settings
UI scrolltap 'unknown sources' 12; sleep 2; answer 2; UI dump p7-unknown-sources

say "start the head unit server"
# The settings screen sometimes closes by itself after the last tap: open it again each try, never press back blindly.
for k in 1 2 3 4; do
  adb shell am start -n "$COMP" >/dev/null 2>&1; sleep 5; settle
  UI tap 'more options'; sleep 2
  UI tap 'head unit server'; sleep 5; answer 3
  if adb shell "ss -ltn 2>/dev/null | grep -q 5277 || netstat -ltn 2>/dev/null | grep -q 5277"; then echo "head unit server is listening (try $k)"; break; fi
  echo "head unit server not listening yet (try $k)"
  adb shell input keyevent 4; sleep 2
done
UI dump p8-server
adb shell "ss -ltn 2>/dev/null | grep 5277 || netstat -ltn 2>/dev/null | grep 5277"

say "permissions Android Auto asks for on first run (granted here so the car screen can start)"
for p in $(adb shell dumpsys package $GH | grep -oE "android\.permission\.[A-Z_]+" | sort -u); do
  adb shell pm grant $GH "$p" >/dev/null 2>&1 || true
done
for c in $(adb shell cmd package query-services --brief -a android.service.notification.NotificationListenerService 2>/dev/null | grep "$GH/" | tr -d '\r '); do
  echo "notification access: $c"; adb shell "cmd notification allow_listener '$c'" 2>&1 | tail -1
done
adb shell settings get secure enabled_notification_listeners | tr ":" "\n" | grep -c gearhead | sed "s/^/android auto listeners enabled: /"

say "desktop head unit"
DHU=$(find dhu -name desktop-head-unit -type f | head -1)
Xvfb :99 -screen 0 2400x1400x24 >/dev/null 2>&1 &
# A wide car screen like the Kona's (1920x720 usable): Android Auto sends 1920x1080 with a black band
# above and below, as it does in such cars.
printf '[general]\ntouch = true\ntouchpad = false\ncontroller = false\ninstrumentcluster = false\nresolution = 1920x1080\nmarginheight = 360\ndpi = 160\nframerate = 30\n\n[sensors]\nlocation = true\nnight_mode = true\ndriving_status = true\nspeed = true\ngear = true\nparking_brake = true\n' > /tmp/car.ini
sleep 2
adb forward tcp:5277 tcp:5277
( cd "$(dirname "$DHU")" && ./desktop-head-unit --help > "$OLDPWD/$L/dhu-help.txt" 2>&1; true )
adb logcat -c
# A head unit plays sound; the CI machine has no sound card, and the head unit gives up without one.
sudo modprobe snd-dummy 2>/dev/null && echo "dummy sound card loaded" || echo "no dummy sound card module"
cat /proc/asound/cards 2>/dev/null | head -4
if ! grep -q "\[" /proc/asound/cards 2>/dev/null; then
  printf 'pcm.!default { type plug slave.pcm "null" }\nctl.!default { type hw card 0 }\n' > ~/.asoundrc
  echo "sound goes to a null device"
fi
# The head unit reads typed commands; with nobody typing it reads "end of input" and quits.
# A pipe that stays open keeps it alive, and lets this script type commands to it.
rm -f /tmp/dhu-in; mkfifo /tmp/dhu-in; ( sleep 100000 > /tmp/dhu-in ) &
# If the link drops (first-run screens restart Android Auto), start the head unit again, as replugging the cable would.
rm -f /tmp/dhu-stop
( cd "$(dirname "$DHU")" && for k in 1 2 3 4 5; do [ -f /tmp/dhu-stop ] && break
    echo "--- head unit start $k at $(date +%T)" >> "$OLDPWD/$L/dhu-out.txt"
    DISPLAY=:99 stdbuf -oL -eL ./desktop-head-unit -c /tmp/car.ini < /tmp/dhu-in 2>&1 | grep -v "ALSA lib" >> "$OLDPWD/$L/dhu-out.txt"
    echo "--- head unit stopped at $(date +%T)" >> "$OLDPWD/$L/dhu-out.txt"
    [ -f /tmp/dhu-stop ] && break
    sleep 20
    adb shell "ss -ltn 2>/dev/null | grep -q 5277" || echo "phone side not listening" >> "$OLDPWD/$L/dhu-out.txt"
  done ) &
for n in 1 2 3 4 5 6; do
  sleep 10
  settle
  UI dump "p9-phone-$n"
  desk "car-$n"
  echo "round $n: head unit alive=$(pgrep -c desktop-head-un || true) top=$(adb shell dumpsys activity activities | grep -m1 topResumedActivity | grep -oE '[a-zA-Z.]+/[A-Za-z.$]+' | head -1)"
  answer 1
done
say "did anything die"
adb logcat -d 2>/dev/null | grep -E "FATAL EXCEPTION|AndroidRuntime: |has died|lowmemorykiller|lmkd.*[Kk]ill|Killing [0-9]+:com.google.android.projection" | cut -c32-260 | awk '!seen[$0]++' | tail -30
say "car screen: look around"
adb shell dumpsys display | grep -E "DisplayDeviceInfo\{\"" | cut -c1-150
CARD=$(adb shell dumpsys display | grep -E "mDisplayId=|DisplayInfo\{\"" | grep -B1 gearhead | grep -oE "mDisplayId=[0-9]+" | head -1 | cut -d= -f2)
[ -z "$CARD" ] && CARD=$(adb shell dumpsys activity displays 2>/dev/null | grep -oE "Display #[0-9]+" | grep -v "#0" | head -1 | tr -dc 0-9)
echo "car display id: ${CARD:-none}"
GEO=$(DISPLAY=:99 xwininfo -root -tree 2>/dev/null | grep "Desktop Head Unit" | grep -oE "[0-9]+x[0-9]+\+[0-9]+\+[0-9]+" | head -1)
echo "car window: ${GEO:-none}"
geo() { [ -n "${GEO:-}" ] || GEO=$(DISPLAY=:99 xwininfo -root -tree 2>/dev/null | grep "Desktop Head Unit" | grep -oE "[0-9]+x[0-9]+\+[0-9]+\+[0-9]+" | head -1); }
shot() { geo; DISPLAY=:99 import -window root -crop "$GEO" +repage "$L/$1.png" 2>/dev/null || true; }
# Tap a button found by its picture (tools/aa-templates), wherever it is on the car screen.
tap_img() {
  local k r
  for k in 1 2 3 4; do
    geo; DISPLAY=:99 import -window root -crop "$GEO" +repage /tmp/now.png 2>/dev/null
    if r=$(python3 tools/find.py /tmp/now.png "tools/aa-templates/$1.png" "${2:-0.8}"); then
      echo "found $1 at $r"; car_tap $(echo "$r" | cut -d" " -f1-2); return 0
    fi
    sleep 3
  done
  echo "not found: $1 (best $r)"; return 1
}
# How much of the car screen the picture covers (what is not black).
cover() {
  python3 - "$L/$1.png" <<'PY'
import sys, cv2
g = cv2.imread(sys.argv[1], cv2.IMREAD_GRAYSCALE)
h, w = g.shape
rows = [y for y in range(h) if (g[y] > 24).mean() > 0.2]
cols = [x for x in range(w) if (g[:, x] > 24).mean() > 0.2]
if rows and cols:
    print(f"picture covers x {cols[0]}..{cols[-1]} y {rows[0]}..{rows[-1]} of {w}x{h}")
else:
    print(f"picture: all black ({w}x{h})")
PY
}
awake() { echo "$1: $(adb shell dumpsys power | grep -E 'mWakefulness=' | tr -d '\r ') head-unit-alive=$(pgrep -c desktop-head-un || true)"; }
where() { adb shell dumpsys activity activities | grep -E "Display #|topResumedActivity" | grep -B1 topResumed | grep -oE "Display #[0-9]+|[a-z.]+/[A-Za-z.]+" | tr '\n' ' '; echo; }
if [ "$STAGE" = music2 ]; then
  STAGE_TEST=1
  say "MUSIC 2: the app was a music source before the car was connected. What is its icon while parked, while driving, and after it stops being a music source"
  adb logcat -G 16M 2>/dev/null || true
  jl() { timeout 20 adb logcat -d -s ETTube 2>/dev/null | cut -c20-220 | grep -vE "visibility|focus=|onPause|onResume" | tail -"${1:-12}"; }
  has() { timeout 20 adb logcat -d -s ETTube 2>/dev/null | grep -c "$1"; }
  dhu() { timeout 5 bash -c "echo '$1' > /tmp/dhu-in" || echo "the head unit did not take: $1"; }
  svc() { echo "music source: $(adb shell dumpsys package com.nexapp.ettube | grep -A2 -E 'enabledComponents|disabledComponents' | tr -d '\r' | tr '\n' ' ' | cut -c1-160)"; }
  oncar() { adb shell dumpsys activity activities | grep -E "Display #|topResumedActivity" | grep -B1 "ettube/.MainActivity" | grep -oE "Display #[0-9]+" | grep -qv "#0$"; }
  svc
  say "parked: the app list, our icon"
  tap_img apps-dots || tap_img apps-split; sleep 6; shot n1-parked-launcher
  tap_img ettube-icon 0.6; sleep 12; alive_or_stop; shot n2-parked-after-icon; where; jl 10
  echo "PARKED: list asked $(has 'car list asked'), on the car display: $(oncar && echo yes || echo no)"
  car_tap 690 330; sleep 14; shot n3-parked-after-row-tap; jl 12
  say "the car moves; the app is closed completely"
  dhu "parking_brake false"; dhu "gear 100"; dhu "speed 14"; dhu "restrict all"; sleep 10
  adb shell am force-stop com.nexapp.ettube; sleep 4; adb logcat -c
  dhu "keycode home"; sleep 8; shot n4-driving-launcher
  tap_img ettube-icon 0.6; sleep 12; alive_or_stop; shot n5-driving-after-icon; where; jl 12
  echo "DRIVING: list asked $(has 'car list asked')"
  car_tap 690 330; sleep 16; shot n6-driving-after-row-tap; jl 14
  if [ "$(has 'drive player: play')" = 0 ]; then
    say "no row was hit: the car's play button instead"
    dhu "keycode media_play"; sleep 18; shot n6b-after-play-key; jl 14
  fi
  sleep 15; shot n7-playing; jl 10
  echo "PLAYER STARTED: $(has 'drive player: play')  HIDDEN SCREEN: $(has 'hidden screen')  VIDEO PLAY: $(has 'drive js video play')  TICKS: $(has 'drive js tick')"
  for k in media_pause media_play media_next; do dhu "keycode $k"; sleep 8; echo "after $k: [$(timeout 20 adb logcat -d -s ETTube 2>/dev/null | grep -E 'media key|drive js video' | tail -2 | cut -c32-110 | tr '\n' '|')]"; done
  shot n8-after-keys
  timeout 20 adb shell dumpsys media_session 2>/dev/null | grep -E "state=PlaybackState|metadata:" | cut -c1-200 | head -4
  timeout 20 adb shell dumpsys display 2>/dev/null | grep -E "ETTubeMusic" | cut -c1-160 | head -2
  say "the car stands again and the test says so: does Android Auto notice, while connected, that the app is no music source any more"
  dhu "speed 0"; dhu "gear 101"; dhu "parking_brake true"; dhu "restrict none"; sleep 8
  adb shell am start -n com.nexapp.ettube/.MainActivity --es ettube_drive off 2>&1 | tail -1
  sleep 20; svc; jl 6
  adb shell input keyevent KEYCODE_HOME; sleep 3
  dhu "keycode home"; sleep 8; shot n9-parked-launcher-after-switch
  tap_img ettube-icon 0.6; sleep 14; shot n10-parked-after-icon; where; jl 10
  oncar && echo "AFTER THE SWITCH: the full screen is on the car display" || echo "AFTER THE SWITCH: NOT on the car display"
  say "what Android Auto wrote"
  timeout 20 adb logcat -d 2>/dev/null | grep -E " [IWEF] (GH|CAR)[A-Za-z_.]*[ ]*:" | grep -iE "ettube|MediaBrowser|media app|browse|PackageChang|package changed" | cut -c32-230 | awk '!seen[$0]++' | tail -45
  say "did the app fall"
  timeout 20 adb logcat -d 2>/dev/null | grep -E "FATAL EXCEPTION|AndroidRuntime: " | grep -A12 -i "ettube" | cut -c32-230 | head -30
  touch /tmp/dhu-stop; pkill -f "sleep 100000" || true; pkill desktop-head-un || true; pkill Xvfb || true
  say "done ($STAGE)"; rm -rf /tmp/aa; exit 0
fi
if [ "$STAGE" = music3 ]; then
  STAGE_TEST=1
  say "MUSIC 3: what makes Android Auto notice, while connected, that the app became a music source (or stopped being one)"
  adb logcat -G 16M 2>/dev/null || true
  SVC=com.nexapp.ettube/com.nexapp.ettube.CarMediaService
  jl() { timeout 20 adb logcat -d -s ETTube 2>/dev/null | cut -c20-220 | grep -vE "visibility|focus=|onPause|onResume|js tick" | tail -"${1:-8}"; }
  has() { timeout 20 adb logcat -d -s ETTube 2>/dev/null | grep -c "$1"; }
  dhu() { timeout 5 bash -c "echo '$1' > /tmp/dhu-in" || echo "the head unit did not take: $1"; }
  svc() { echo "music source: $(adb shell dumpsys package com.nexapp.ettube | grep -A2 -E 'enabledComponents|disabledComponents' | tr -d '\r' | tr '\n' ' ' | cut -c1-160)"; }
  oncar() { adb shell dumpsys activity activities | grep -E "Display #|topResumedActivity" | grep -B1 "ettube/.MainActivity" | grep -oE "Display #[0-9]+" | grep -qv "#0$"; }
  aalog() { timeout 20 adb logcat -d 2>/dev/null | grep -E " [IWEF] (GH|CAR)[A-Za-z_.]*[ ]*:" | grep -iE "ettube|package|launcher|AppProvider|media app|MediaApp|categor|AppList|app list" | cut -c32-230 | awk '!seen[$0]++' | tail -"${1:-18}"; }
  # Tap the icon and say what it opened. The app is closed after each try, so it changes nothing by itself.
  probe() {
    dhu "keycode home"; sleep 8; shot "$1-launcher"
    tap_img ettube-icon 0.6; sleep 12; alive_or_stop; shot "$1-after-icon"
    if oncar; then echo "RESULT $1: FULL SCREEN (parked app)"
    elif [ "$(has 'car list asked')" != 0 ]; then echo "RESULT $1: MUSIC LIST"
    else echo "RESULT $1: NEITHER"; fi
    jl 5; svc
    adb shell am force-stop com.nexapp.ettube; sleep 3
  }
  svc
  tap_img apps-dots || tap_img apps-split; sleep 6
  say "0. as installed: not a music source"
  adb logcat -c; probe p0
  say "A. the app itself switched the music source on when its screen came up (the usual way, without restarting the app); it was then closed"
  adb logcat -c; sleep 20; echo "--- Android Auto since"; aalog; probe pA
  say "B. the music source switched off and on again the hard way (the system restarts the app)"
  adb logcat -c; adb shell pm disable "$SVC" 2>&1 | tail -1; sleep 4; adb shell pm enable "$SVC" 2>&1 | tail -1; sleep 22; echo "--- Android Auto since"; aalog; probe pB
  adb shell pm enable "$SVC" >/dev/null 2>&1
  say "D. the app installed again over itself"
  adb logcat -c; adb install -r ET-Tube.apk 2>&1 | tail -1; sleep 25; echo "--- Android Auto since"; aalog; adb shell pm enable "$SVC" >/dev/null 2>&1; probe pD
  adb shell pm enable "$SVC" >/dev/null 2>&1
  say "E. the car unplugged and plugged in again, the app being a music source"
  adb logcat -c; svc; pkill desktop-head-un || true; sleep 55; GEO=""; shot pE-reconnected
  echo "head unit alive=$(pgrep -c desktop-head-un || true)"; echo "--- Android Auto since"; aalog 10
  tap_img apps-dots || tap_img apps-split; sleep 6; probe pE
  say "F. now the other way: the music source switched off the hard way"
  adb logcat -c; adb shell pm disable "$SVC" 2>&1 | tail -1; sleep 25; echo "--- Android Auto since"; aalog; probe pF
  adb shell pm disable "$SVC" >/dev/null 2>&1
  say "G. and the app installed again over itself, not a music source"
  adb logcat -c; adb install -r ET-Tube.apk 2>&1 | tail -1; sleep 25; adb shell pm disable "$SVC" >/dev/null 2>&1; echo "--- Android Auto since"; aalog; probe pG
  touch /tmp/dhu-stop; pkill -f "sleep 100000" || true; pkill desktop-head-un || true; pkill Xvfb || true
  say "done ($STAGE)"; rm -rf /tmp/aa; exit 0
fi
if [ "$STAGE" = music4 ]; then
  STAGE_TEST=1
  say "MUSIC 4: the app is a music source and a parked app at once. Android Auto's own words about which of the two it keeps, in full"
  timeout 30 adb logcat -d 2>/dev/null | grep -E " [IWEF] (GH|CAR)[A-Za-z_.]*[ ]*:" | grep -E "AvailableAppFinder|AppProvider|ProjectionApp|MediaPackageInfo|VALIDATOR.*ettube|ettube" | cut -c32-1800 | awk '!seen[$0]++' | head -60
  say "the whole list of apps Android Auto found"
  timeout 30 adb logcat -d 2>/dev/null | grep -E "GH\.[A-Za-z]*App[A-Za-z]*[ ]*:" | cut -c32-900 | awk '!seen[$0]++' | head -40
  touch /tmp/dhu-stop; pkill -f "sleep 100000" || true; pkill desktop-head-un || true; pkill Xvfb || true
  say "done ($STAGE)"; rm -rf /tmp/aa; exit 0
fi
if [ "$STAGE" = keys2 ]; then
  STAGE_TEST=1
  say "KEYS 2: the app plays on the PHONE screen (a music source in Android Auto's eyes); the car's buttons are pressed"
  adb logcat -c
  adb shell am start -n com.nexapp.ettube/.MainActivity -d "https://et-tube.pages.dev/test-sound.html" 2>&1 | tail -1
  sleep 25; alive_or_stop; shot q1-car; where
  kt() { echo "$1: [$(timeout 20 adb logcat -d -s ETTube 2>/dev/null | grep -E 'media key|media button' | tail -1 | cut -c20-110)] [$(timeout 20 adb logcat -d -s ETTube 2>/dev/null | grep 'js tick' | tail -1 | cut -c50-110)]"; }
  sess() { timeout 20 adb shell dumpsys media_session 2>/dev/null | grep -E "Media button session|package=|state=PlaybackState" | cut -c1-110 | tr '\n' ' '; echo; }
  kt "before any key"; sess
  for k in media_next media_previous media_pause media_play media_next; do
    echo "keycode $k" > /tmp/dhu-in; sleep 12; alive_or_stop; kt "after $k"
  done
  shot q2-car-after; sess
  say "what our app wrote"
  timeout 20 adb logcat -d -s ETTube 2>/dev/null | cut -c20-200 | grep -vE "tick|visibility" | tail -40
  say "what Android Auto wrote about media"
  timeout 20 adb logcat -d 2>/dev/null | grep -E " [IWEF] (GH|CAR)[A-Za-z_.]*[ ]*:" | grep -iE "ettube|youtube.music|mediabrowser|media app|MediaApp|primary|KEYCODE_MEDIA|media key|MediaKey" | cut -c32-230 | awk '!seen[$0]++' | tail -40
  grep -v "ALSA lib" "$L/dhu-out.txt" | tail -8
  touch /tmp/dhu-stop; pkill -f "sleep 100000" || true; pkill desktop-head-un || true; pkill Xvfb || true
  say "done ($STAGE)"; rm -rf /tmp/aa; exit 0
fi
say "open E.T Tube from Android Auto's own app list"
adb logcat -c
adb logcat -G 16M 2>/dev/null || true   # room for several minutes of log
oncar() { adb shell dumpsys activity activities | grep -E "Display #|topResumedActivity" | grep -B1 "ettube/.MainActivity" | grep -oE "Display #[0-9]+" | grep -qv "#0$"; }
OK=0
for n in 1 2 3 4; do
  tap_img apps-dots || tap_img apps-split; sleep 6; shot "t1-launcher-$n"
  tap_img ettube-icon 0.6; sleep 12
  if oncar; then OK=1; break; fi
  tap_img ettube-icon 0.6; sleep 12
  if oncar; then OK=1; break; fi
  adb shell am force-stop com.nexapp.ettube
done
if [ "$OK" != 1 ] && [ -n "${CARD:-}" ]; then
  say "the icon was not found by its picture: opening the app on the car screen directly"
  adb shell am start --display "$CARD" -n com.nexapp.ettube/.MainActivity 2>&1 | tail -2
  sleep 12; oncar && OK=1
fi
shot t2-app-opened; UI dump t2-phone
where
if [ "$OK" != 1 ]; then
  say "E.T Tube did not open on the car screen: stopping here, nothing below would mean anything"
  touch /tmp/dhu-stop; pkill -f "sleep 100000" || true; pkill desktop-head-un || true; pkill Xvfb || true
  exit 0
fi
adb logcat -d -s ETTube 2>/dev/null | cut -c32-200 | tail -20
say "Android's one-time note about full screen: press Got it, as the driver would"
tap_img got-it 0.75; sleep 3; shot t2b-after-got-it
STAGE_TEST=1
if [ "$STAGE" = keys4 ]; then
  say "KEYS 4: music source only while on the car screen. The app plays; the car's buttons; then leave and come back by the icon"
  adb shell am start -n com.nexapp.ettube/.MainActivity -d "https://et-tube.pages.dev/test-sound.html" 2>&1 | tail -1
  sleep 25; alive_or_stop; shot k1-playing; where
  kt() { echo "$1: [$(timeout 20 adb logcat -d -s ETTube 2>/dev/null | grep -E 'media key|media button' | tail -1 | cut -c20-110)] [$(timeout 20 adb logcat -d -s ETTube 2>/dev/null | grep 'js tick' | tail -1 | cut -c50-110)]"; }
  press() { for k in media_next media_previous media_pause media_play; do timeout 5 bash -c "echo 'keycode $k' > /tmp/dhu-in" || echo "the head unit did not take $k"; sleep 9; alive_or_stop; kt "$1, after $k"; done; }
  timeout 20 adb logcat -d -s ETTube 2>/dev/null | grep -E "car music|car media" | cut -c20-120 | tail -4
  press "on the car screen"
  sleep 20; press "a little later"
  for r in 1 2; do
    say "leave by the car's Home key, come back by the icon ($r)"
    timeout 5 bash -c "echo 'keycode home' > /tmp/dhu-in"; sleep 12; shot "k3-left-$r"; where
    tap_img ettube-icon 0.6 || { tap_img apps-dots || tap_img apps-split; sleep 5; shot "k3-apps-$r"; tap_img ettube-icon 0.6; }
    sleep 12; shot "k3-back-$r"; where
    oncar && echo "ROUND $r: back on the car screen" || echo "ROUND $r: NOT back on the car screen"
  done
  say "what our app wrote"
  timeout 20 adb logcat -d -s ETTube 2>/dev/null | cut -c20-200 | grep -vE "tick|visibility" | tail -50
  say "what Android Auto wrote"
  timeout 20 adb logcat -d 2>/dev/null | grep -E " [IWEF] (GH|CAR)[A-Za-z_.]*[ ]*:" | grep -iE "KEYCODE_MEDIA|media key|MediaKey|ettube|media app|primary|MediaBrowser" | cut -c32-230 | awk '!seen[$0]++' | tail -40
  touch /tmp/dhu-stop; pkill -f "sleep 100000" || true; pkill desktop-head-un || true; pkill Xvfb || true
  say "done ($STAGE)"; rm -rf /tmp/aa; exit 0
fi
if [ "$STAGE" = music1 ]; then
  say "MUSIC 1: the car moves, the app is closed. The icon must open the car's own music screen, and music must play without any screen of the app"
  jl() { timeout 20 adb logcat -d -s ETTube 2>/dev/null | cut -c20-220 | grep -vE "visibility|focus=|onPause|onResume" | tail -"${1:-12}"; }
  has() { timeout 20 adb logcat -d -s ETTube 2>/dev/null | grep -c "$1"; }
  dhu() { timeout 5 bash -c "echo '$1' > /tmp/dhu-in" || echo "the head unit did not take: $1"; }
  svc() { echo "music source: $(adb shell dumpsys package com.nexapp.ettube | grep -A3 -E 'enabledComponents|disabledComponents' | tr -d '\r' | tr '\n' ' ' | cut -c1-200)"; }
  say "the test says: the car moves (in place of the phone's movement sensing); the last music is the test page"
  adb shell am start -n com.nexapp.ettube/.MainActivity --es ettube_drive on --es ettube_music "https://et-tube.pages.dev/test-sound.html" 2>&1 | tail -1
  sleep 6; jl 6; svc
  dhu "parking_brake false"; dhu "gear 100"; dhu "speed 14"; dhu "restrict all"
  sleep 12; alive_or_stop; shot m1-driving; where; jl 8; svc
  say "the app is closed completely: the cold start in the middle of a drive"
  adb shell am force-stop com.nexapp.ettube; sleep 4; adb logcat -c
  dhu "keycode home"; sleep 8; shot m2-driving-launcher
  tap_img ettube-icon 0.6; sleep 12; alive_or_stop; shot m3-after-icon; where; jl 12
  echo "LIST ASKED: $(has 'car list asked')"
  say "a tap where the first row of the list should be"
  car_tap 690 330; sleep 16; shot m4-after-row-tap; jl 14
  if [ "$(has 'drive player: play')" = 0 ]; then
    say "no row was hit: the car's play button instead"
    dhu "keycode media_play"; sleep 18; shot m4b-after-play-key; jl 14
  fi
  sleep 15; shot m5-playing; jl 10
  echo "PLAYER STARTED: $(has 'drive player: play')  HIDDEN SCREEN: $(has 'hidden screen')  VIDEO PLAY: $(has 'drive js video play')  TICKS: $(has 'drive js tick')"
  for k in media_pause media_play media_next; do dhu "keycode $k"; sleep 8; echo "after $k: [$(timeout 20 adb logcat -d -s ETTube 2>/dev/null | grep -E 'media key|drive js video' | tail -2 | cut -c32-110 | tr '\n' '|')]"; done
  shot m6-after-keys
  timeout 20 adb shell dumpsys media_session 2>/dev/null | grep -E "ETTube|state=PlaybackState|metadata:" | cut -c1-200 | head -6
  timeout 20 adb shell dumpsys display 2>/dev/null | grep -E "ETTubeMusic" | cut -c1-160 | head -3
  say "back to the launcher while it plays: what does the icon open now"
  dhu "keycode home"; sleep 8; shot m7-launcher-playing
  tap_img ettube-icon 0.6; sleep 10; shot m8-icon-while-playing
  say "the car stands again: the test says so, and the icon must open the full screen"
  dhu "speed 0"; dhu "gear 101"; dhu "parking_brake true"; dhu "restrict none"; sleep 8
  adb shell am start -n com.nexapp.ettube/.MainActivity --es ettube_drive off 2>&1 | tail -1
  sleep 8; svc; jl 8
  adb shell input keyevent KEYCODE_HOME; sleep 3
  dhu "keycode home"; sleep 8; shot m9-parked-launcher
  tap_img ettube-icon 0.6; sleep 14; shot m10-parked-after-icon; where; jl 12
  oncar && echo "PARKED AGAIN: the full screen is on the car display" || echo "PARKED AGAIN: NOT on the car display"
  say "what Android Auto wrote"
  timeout 20 adb logcat -d 2>/dev/null | grep -E " [IWEF] (GH|CAR)[A-Za-z_.]*[ ]*:" | grep -iE "ettube|MediaBrowser|media app|browse" | cut -c32-230 | awk '!seen[$0]++' | tail -40
  say "did the app fall"
  timeout 20 adb logcat -d 2>/dev/null | grep -E "FATAL EXCEPTION|AndroidRuntime: " | grep -A12 -i "ettube" | cut -c32-230 | head -30
  touch /tmp/dhu-stop; pkill -f "sleep 100000" || true; pkill desktop-head-un || true; pkill Xvfb || true
  say "done ($STAGE)"; rm -rf /tmp/aa; exit 0
fi
if [ "$STAGE" = drive1 ]; then
  say "DRIVE 1: the app plays on the car screen, then the car starts moving. What does Android Auto do with it, with the icon, with the sound"
  adb shell am start -n com.nexapp.ettube/.MainActivity -d "https://et-tube.pages.dev/test-sound.html" 2>&1 | tail -1
  sleep 25; alive_or_stop; shot d1-parked-playing; where
  jl() { timeout 20 adb logcat -d -s ETTube 2>/dev/null | cut -c20-200 | grep -vE "visibility" | tail -"${1:-12}"; }
  tick() { echo "$1: [$(timeout 20 adb logcat -d -s ETTube 2>/dev/null | grep 'js tick' | tail -1 | cut -c20-110)]"; }
  dhu() { timeout 5 bash -c "echo '$1' > /tmp/dhu-in" || echo "the head unit did not take: $1"; }
  kt() { echo "$1: [$(timeout 20 adb logcat -d -s ETTube 2>/dev/null | grep -E 'media key|media button' | tail -1 | cut -c20-110)]"; }
  tick "parked, playing"
  say "the car starts moving (restrict all, gear drive, speed 14 m/s)"
  dhu "parking_brake false"; dhu "gear 100"; dhu "speed 14"; dhu "restrict all"
  sleep 15; alive_or_stop; shot d2-driving-app; where; tick "driving, 15s"; jl 14
  sleep 20; shot d2b-driving-app-later; where; tick "driving, 35s"
  for k in media_next media_pause media_play; do dhu "keycode $k"; sleep 8; kt "driving, after $k"; done
  say "driving: home, the app list, tap our icon"
  dhu "keycode home"; sleep 10; shot d3-driving-home; where; tick "driving, at home"
  tap_img apps-dots || tap_img apps-split; sleep 6; shot d4-driving-launcher
  tap_img ettube-icon 0.6; sleep 12; shot d5-driving-after-tap; where; tick "driving, after the icon tap"; jl 16
  say "driving: the app is closed completely, then the icon again (the cold start in the middle of a drive)"
  adb shell am force-stop com.nexapp.ettube; sleep 4
  dhu "keycode home"; sleep 6
  tap_img apps-dots || tap_img apps-split; sleep 6; shot d6-driving-launcher-cold
  tap_img ettube-icon 0.6; sleep 12; shot d7-driving-cold-after-tap; where; jl 10
  say "parked again"
  dhu "speed 0"; dhu "gear 101"; dhu "parking_brake true"; dhu "restrict none"
  sleep 10; dhu "keycode home"; sleep 6
  tap_img apps-dots || tap_img apps-split; sleep 6; shot d8-parked-launcher
  tap_img ettube-icon 0.6; sleep 14; shot d9-parked-after-tap; where; jl 14
  oncar && echo "PARKED AGAIN: on the car screen" || echo "PARKED AGAIN: NOT on the car screen"
  say "what Android Auto wrote"
  timeout 20 adb logcat -d 2>/dev/null | grep -E " [IWEF] (GH|CAR)[A-Za-z_.]*[ ]*:" | grep -iE "ettube|restrict|driving|parked|UxRestrict|blocked|not allowed|media app|primary" | cut -c32-230 | awk '!seen[$0]++' | tail -50
  grep -v "ALSA lib" "$L/dhu-out.txt" | tail -12
  touch /tmp/dhu-stop; pkill -f "sleep 100000" || true; pkill desktop-head-un || true; pkill Xvfb || true
  say "done ($STAGE)"; rm -rf /tmp/aa; exit 0
fi
if [ "$STAGE" = keys3 ]; then
  YM=com.google.android.apps.youtube.music
  say "KEYS 3: where do the car's buttons go: with another music app there, with it closed, with it switched off"
  adb shell am start -n com.nexapp.ettube/.MainActivity -d "https://et-tube.pages.dev/test-sound.html" 2>&1 | tail -1
  sleep 25; alive_or_stop; shot k1-playing; where
  kt() { echo "$1: [$(timeout 20 adb logcat -d -s ETTube 2>/dev/null | grep -E 'media key|media button' | tail -1 | cut -c20-110)] [$(timeout 20 adb logcat -d -s ETTube 2>/dev/null | grep 'js tick' | tail -1 | cut -c50-110)]"; }
  sess() { timeout 20 adb shell dumpsys media_session 2>/dev/null | grep -E "Media button session|package=|state=PlaybackState" | cut -c1-100 | tr '\n' ' '; echo; }
  press() { for k in media_next media_previous media_pause media_play; do timeout 5 bash -c "echo 'keycode $k' > /tmp/dhu-in" || echo "the head unit did not take $k"; sleep 9; alive_or_stop; kt "$1, after $k"; done; }
  say "A. the other music app is installed and was never opened"; sess; press A
  say "B. the other music app is closed (force stop)"; adb shell am force-stop $YM; sleep 3; sess; press B
  say "C. the other music app is switched off"; adb shell pm disable-user --user 0 $YM 2>&1 | tail -1; sleep 6; sess; press C
  shot k2-end; where; sess
  say "what our app wrote"
  timeout 20 adb logcat -d -s ETTube 2>/dev/null | cut -c20-200 | grep -vE "tick|visibility" | tail -40
  say "what Android Auto wrote about the keys"
  timeout 20 adb logcat -d 2>/dev/null | grep -E " [IWEF] (GH|CAR)[A-Za-z_.]*[ ]*:" | grep -iE "KEYCODE_MEDIA|media key|MediaKey|keyevent|youtube.music|ettube|media app|primary" | cut -c32-230 | awk '!seen[$0]++' | tail -40
  grep -v "ALSA lib" "$L/dhu-out.txt" | grep -v "no frame" | tail -8
  touch /tmp/dhu-stop; pkill -f "sleep 100000" || true; pkill desktop-head-un || true; pkill Xvfb || true
  say "done ($STAGE)"; rm -rf /tmp/aa; exit 0
fi
if [ "$STAGE" = keys ]; then
  say "KEYS: a live channel plays on the car screen; then the car's own next, previous, pause and play buttons"
  adb shell am start -n com.nexapp.ettube/.MainActivity -d "https://et-tube.pages.dev/live.html?play=Euronews" 2>&1 | tail -1
  sleep 30; alive_or_stop; shot k1-channel; where; cover k1-channel
  kt() { echo "$1: [$(adb logcat -d -s ETTube 2>/dev/null | grep -E 'media key|media button' | tail -1 | cut -c20-110)] [$(adb logcat -d -s ETTube 2>/dev/null | grep 'js tick' | tail -1 | cut -c50-110)]"; }
  kt "before any key"
  for k in media_next media_previous media_pause media_play; do
    echo "keycode $k" > /tmp/dhu-in; sleep 14; alive_or_stop; kt "after $k"
  done
  shot k2-after-keys; where
  say "what our app wrote"
  adb logcat -d -s ETTube 2>/dev/null | cut -c20-200 | grep -vE "tick|visibility" | tail -45
  say "the phone's media sessions"
  adb shell dumpsys media_session 2>/dev/null | grep -E "Media button session|ETTube|package=|active=|state=PlaybackState" | head -24
  say "what Android Auto wrote about media"
  adb logcat -d 2>/dev/null | grep -E " [IWEF] (GH|CAR)[A-Za-z_.]*[ ]*:" | grep -iE "ettube|mediabrowser|media app|MediaApp|primary" | cut -c32-230 | awk '!seen[$0]++' | tail -30
  grep -v "ALSA lib" "$L/dhu-out.txt" | tail -12
  touch /tmp/dhu-stop; pkill -f "sleep 100000" || true; pkill desktop-head-un || true; pkill Xvfb || true
  say "done ($STAGE)"; rm -rf /tmp/aa; exit 0
fi
say "STABILITY 1: a live channel with sound on the car screen, three minutes, nothing touched"
adb shell am start -n com.nexapp.ettube/.MainActivity -d "https://et-tube.pages.dev/live.html?play=Euronews" 2>&1 | tail -1
sleep 30; alive_or_stop; shot s1-channel; where; cover s1-channel
ghp() { adb shell "ps -A -o PID,NAME 2>/dev/null | grep -E 'gearhead|nexapp.ettube'" | tr -d '\r' | awk '{printf "%s=%s ", $2, $1}'; }
ndisp() { adb shell dumpsys display | grep -cE 'DisplayDeviceInfo\{"'; }
starts() { grep -c "head unit start" "$L/dhu-out.txt"; }
life() { adb logcat -d -s ETTube 2>/dev/null | grep -cE "onStop|onStart|onPause|onResume|onCreate|config |dim asked|woke the phone"; }
P0="$(ghp)"; S0=$(starts); L0=$(life); N0=$(ndisp)
echo "at start: processes [$P0] head-unit-starts=$S0 displays=$N0 our-lifecycle-lines=$L0"
mkdir -p /tmp/flick
for n in $(seq 1 90); do
  sleep 2
  geo; DISPLAY=:99 import -window root -crop "$GEO" +repage "/tmp/flick/f$(printf %03d $n).png" 2>/dev/null
  if [ $((n % 15)) = 0 ]; then
    cp "/tmp/flick/f$(printf %03d $n).png" "$L/s2-quiet-$n.png"
    echo "t+$((n*2))s: processes [$(ghp)] head-unit=$(pgrep -c desktop-head-un || true) starts=$(starts) displays=$(ndisp) lifecycle=$(life)"
  fi
done
python3 - <<'PY'
import glob, cv2
files = sorted(glob.glob('/tmp/flick/f*.png'))
dark = []; prev = None; jumps = []
for f in files:
    g = cv2.imread(f, cv2.IMREAD_GRAYSCALE)
    if g is None: dark.append(f[-8:-4] + '?'); continue
    lit = float((g > 24).mean())
    if lit < 0.10: dark.append(f[-8:-4])
    # the launcher bar or another screen taking over shows as a big jump in the lit area
    if prev is not None and abs(lit - prev) > 0.35: jumps.append((f[-8:-4], round(prev, 2), round(lit, 2)))
    prev = lit
print(f"pictures taken: {len(files)}  nearly black: {len(dark)} {dark[:12]}  sudden changes: {len(jumps)} {jumps[:8]}")
PY
echo "at end:   processes [$(ghp)] head-unit-starts=$(starts) displays=$(ndisp) our-lifecycle-lines=$(life)"
[ "$P0" = "$(ghp)" ] && echo "STABLE: no process restarted" || echo "CHANGED: a process restarted (was [$P0])"
[ "$S0" = "$(starts)" ] && echo "STABLE: the head unit never reconnected" || echo "CHANGED: the head unit reconnected"
[ "$L0" = "$(life)" ] && echo "STABLE: our app was never stopped or restarted" || echo "CHANGED: our app went through stop/start"
ticks() { echo "$1: $(adb logcat -d -s ETTube 2>/dev/null | grep 'js tick' | tail -1 | cut -c32-140)"; }
ticks "after three minutes"

alive_or_stop
say "STABILITY 2: back to Android Auto's own screen and into the app again, three times"
for r in 1 2 3; do
  alive_or_stop
  # The app fills the whole car screen, so Android Auto's bar is hidden: the car's own Home key leaves it.
  echo "keycode home" > /tmp/dhu-in; sleep 15; shot "s3-left-$r"; where; ticks "round $r, away"
  echo "round $r away: processes [$(ghp)] starts=$(starts) displays=$(ndisp)"
  tap_img ettube-icon 0.6 || { tap_img apps-dots || tap_img apps-split; sleep 5; shot "s3-apps-$r"; tap_img ettube-icon 0.6; }
  sleep 12; shot "s3-back-$r"; where; ticks "round $r, back"
  echo "round $r back: processes [$(ghp)] starts=$(starts) displays=$(ndisp)"
done
adb logcat -d -s ETTube 2>/dev/null | cut -c32-170 | grep -E "left the|back on|sound|onStop|onStart|dim|woke|config|removed|moved" | tail -40
[ "$S0" = "$(starts)" ] && echo "STABLE: the head unit never reconnected" || echo "CHANGED: the head unit reconnected"

alive_or_stop
say "play the test video on the car screen"
adb shell am start -n com.nexapp.ettube/.MainActivity -d "https://et-tube.pages.dev/test.html" 2>&1 | tail -2
sleep 12; shot t3-video; where; cover t3-video
say "forty seconds of quiet: does the car screen flicker (a picture every 5 s)"
for n in 1 2 3 4 5 6 7 8; do sleep 5; shot "t4-quiet-$n"; done
awake "before power"
ticks() { echo "$1: $(adb logcat -d -s ETTube 2>/dev/null | grep 'js tick' | tail -1 | cut -c32-140)"; }
ticks "before power"
say "power button on the phone, small black screen still on"
adb shell input keyevent 223; sleep 1; awake "  1 s after the button"
for n in 1 2 3 4 5 6; do sleep 3; shot "t5-power-$n"; awake "power +$((n*3))s"; done
ticks "after power"
say "two more presses"
for n in 1 2; do adb shell input keyevent 223; sleep 1; awake "  1 s after the button"; sleep 10; shot "t6-press-$n"; awake "press $n +10s"; ticks "press $n"; done
where
say "now without the small black screen: long press closes it, then power"
adb shell input keyevent 224; adb shell wm dismiss-keyguard; sleep 3
adb shell input swipe 540 1700 540 1700 1500; sleep 4; where
adb shell input keyevent 223; sleep 1; awake "  1 s after the button"
for n in 1 2 3 4 5 6; do sleep 5; shot "t7-asleep-$n"; awake "asleep +$((n*5))s"; ticks "asleep +$((n*5))s"; done
adb shell input keyevent 224; adb shell wm dismiss-keyguard; sleep 5; shot t8-awake-again; ticks "awake again"; where
say "what our app wrote"
adb logcat -d -s ETTube 2>/dev/null | cut -c32-220 | grep -v "tick" | tail -120
echo "video ticks: $(adb logcat -d -s ETTube 2>/dev/null | grep -c tick)"
adb logcat -d -s ETTube 2>/dev/null | grep tick | cut -c32-200 | tail -4
say "what Android Auto wrote about our app and about the screen"
adb logcat -d 2>/dev/null | grep -E " [IWEF] (GH|CAR)[A-Za-z_.]*[ ]*:" | grep -iE "ettube|focus|video|PROJECTION|disconnect|screen|power|lock|ParkedApp|parked|launch" | cut -c32-240 | awk '!seen[$0]++' | tail -60
adb logcat -d 2>/dev/null | grep -E "FATAL EXCEPTION|ANR in|has died" | cut -c32-200 | tail -12

say "Android Auto's own log: words about dropping or restarting the link"
adb logcat -d 2>/dev/null | grep -E " [IWEF] (GH|CAR|GH_|CAR_)[A-Za-z_.]*[ ]*:" | grep -iE "disconnect|reconnect|teardown|tear down|session (end|stop)|projection (stop|end)|byebye|connection lost|restart" | cut -c20-220 | awk '!seen[substr($0,14)]++' | tail -25
say "what the phone says about the connection"
adb shell cmd statusbar expand-notifications; sleep 2; UI dump p10-notifications; adb shell cmd statusbar collapse
adb logcat -d 2>/dev/null | grep -E " [IWEF] (GH|CAR|GH_|CAR_)[A-Za-z_.]*[ ]*:" | cut -c32-230 | awk '!seen[$0]++' | tail -90 > "$L/aa-logcat.txt"
adb logcat -d 2>/dev/null | grep -E " [WEF] " | grep -iE "gearhead|carservice|car\.|projection" | grep -v AccessibilityNodeInfoDumper | cut -c32-230 | awk '!seen[$0]++' | tail -40 > "$L/aa-warnings.txt"
adb shell dumpsys activity services $GH 2>/dev/null | grep -E "ServiceRecord" | cut -c1-160 | head -12
echo "head unit process alive: $(pgrep -c desktop-head-un || true)"
DISPLAY=:99 xwininfo -root -tree 2>/dev/null | grep -vE "^$" | head -30
DISPLAY=:99 glxinfo 2>/dev/null | grep -E "OpenGL renderer|direct rendering" | head -3
grep -v "ALSA lib" "$L/dhu-out.txt" | tail -20
adb shell dumpsys display | grep -E "DisplayDeviceInfo\{\"" | cut -c1-120
adb shell dumpsys activity activities | grep -E "Display #|topResumedActivity" | head -12
say "YouTube's own video page on the wide car screen"
adb shell input keyevent 224; adb shell wm dismiss-keyguard; sleep 2
adb shell am start -n com.nexapp.ettube/.MainActivity -d "https://m.youtube.com/watch?v=aqz-KE-bpKQ" 2>&1 | tail -1
sleep 25; shot t9-youtube-page; cover t9-youtube-page; where
adb logcat -d -s ETTube 2>/dev/null | grep -E "screen |page |full screen" | cut -c32-200 | tail -8
touch /tmp/dhu-stop; pkill -f "sleep 100000" || true; pkill desktop-head-un || true; pkill Xvfb || true
say "done ($STAGE)"
rm -rf /tmp/aa
exit 0
