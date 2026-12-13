#!/usr/bin/env bash
# Runs on the CI emulator. Writes everything it sees into ./report for reading afterwards.
set -u
PKG=com.nexapp.ettube
R=report
mkdir -p "$R"
log() { echo "=== $*" | tee -a "$R/steps.txt"; }
shot() { adb exec-out screencap -p > "$R/$1.png" 2>/dev/null || true; }
acts() {
  adb shell dumpsys activity activities 2>/dev/null \
    | grep -E "Display #|topResumedActivity|ResumedActivity|mFocusedApp|\* Hist|state=|visible=" \
    | grep -E "Display #|Resumed|ettube|launcher" > "$R/activities-$1.txt" || true
}
jlog() { adb logcat -d -s ETTube:I 2>/dev/null > "$R/journal-$1.txt" || true; }

log "install"
adb install -r ET-Tube.apk | tee -a "$R/steps.txt"

log "second screen (stands in for the car)"
adb shell settings put global overlay_display_devices 1920x720/160
sleep 6
adb shell dumpsys display | grep -E "mDisplayId=|DisplayDeviceInfo\{" | head -20 > "$R/displays.txt"
CAR=$(adb shell dumpsys display | grep -oE "mDisplayId=[0-9]+" | cut -d= -f2 | sort -n | tail -1 | tr -d '\r')
echo "car display id: $CAR" | tee -a "$R/steps.txt"
adb logcat -c

log "1. open on the car screen with the test video"
adb shell am start --display "$CAR" -n $PKG/.MainActivity -d "https://et-tube.pages.dev/test.html" | tee -a "$R/steps.txt"
sleep 30
shot 1-started; acts 1-started; jlog 1-started

log "2. phone screen off for 40 seconds"
adb shell input keyevent 223
sleep 40
acts 2-screen-off; jlog 2-screen-off
adb shell dumpsys power | grep -E "mWakefulness=|Wake Locks: size|ettube" > "$R/power-2-screen-off.txt"

log "3. phone screen on again"
adb shell input keyevent 224
adb shell wm dismiss-keyguard
sleep 20
shot 3-screen-on; acts 3-screen-on; jlog 3-screen-on

log "4. touch the black phone screen away"
adb shell input tap 500 1200
sleep 8
shot 4-dim-closed; acts 4-dim-closed; jlog 4-dim-closed

log "5. the real site on the car screen"
adb shell am force-stop $PKG
adb logcat -c
adb shell am start --display "$CAR" -n $PKG/.MainActivity -d "https://m.youtube.com/watch?v=aqz-KE-bpKQ" | tee -a "$R/steps.txt"
sleep 45
shot 5-youtube; acts 5-youtube; jlog 5-youtube

log "6. on the phone itself (no car screen): no black screen must appear"
adb shell am force-stop $PKG
adb logcat -c
adb shell am start -n $PKG/.MainActivity -d "https://et-tube.pages.dev/test.html" | tee -a "$R/steps.txt"
sleep 25
shot 6-phone-only; acts 6-phone-only; jlog 6-phone-only

adb logcat -d -t 3000 2>/dev/null | grep -iE "ettube|AndroidRuntime|FATAL" | tail -200 > "$R/logcat-tail.txt" || true
log "done"
ls -la "$R"
exit 0
