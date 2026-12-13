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
UI() { python3 tools/ui.py "$@"; }
# The usual first-run questions: answer whichever is on screen, a few rounds.
answer() {
  local i
  for i in $(seq 1 "${1:-6}"); do
    UI tap '^(accept|i agree|agree|continue|next|allow|while using the app|ok|got it|turn on|done|yes|start|confirm|allow all the time|only this time)$' || break
    sleep 2.5
  done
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
adb shell input keyevent 4; sleep 2

say "start the head unit server"
UI tap 'more options'; sleep 2
UI tap 'head unit server'; sleep 4; answer 3; UI dump p8-server
adb shell "ss -ltn 2>/dev/null | grep 5277 || netstat -ltn 2>/dev/null | grep 5277"

say "desktop head unit"
DHU=$(find dhu -name desktop-head-unit -type f | head -1)
Xvfb :99 -screen 0 1920x1080x24 >/dev/null 2>&1 &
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
( cd "$(dirname "$DHU")" && DISPLAY=:99 stdbuf -oL -eL ./desktop-head-unit < /tmp/dhu-in > "$OLDPWD/$L/dhu-out.txt" 2>&1; echo "head unit exited with code $?" >> "$OLDPWD/$L/dhu-out.txt" ) &
for n in 1 2 3 4 5 6; do
  sleep 12
  settle
  UI dump "p9-phone-$n"
  desk "car-$n"
  answer 3
done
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
say "done ($STAGE)"
rm -rf /tmp/aa
exit 0
