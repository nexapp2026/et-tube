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
    | grep -E "Display #|topResumedActivity|ResumedActivity|\* Hist" \
    | grep -E "Display #|Resumed|ettube" > "$R/activities-$1.txt" || true
}
jlog() { adb logcat -d -s ETTube:I 2>/dev/null > "$R/journal-$1.txt" || true; }
awake() { echo "$1: $(adb shell dumpsys power | grep -E 'mWakefulness=' | tr -d '\r ')" | tee -a "$R/steps.txt"; }

log "install"
adb install -r ET-Tube.apk | tee -a "$R/steps.txt"
# The question about notifications would sit on top of the screen during the tests.
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>&1 | tee -a "$R/steps.txt"

log "second screen (stands in for the car)"
adb shell settings put global overlay_display_devices 1920x720/160
sleep 6
CAR=$(adb shell dumpsys display | grep -oE "mDisplayId=[0-9]+" | cut -d= -f2 | sort -n | tail -1 | tr -d '\r')
echo "car display id: $CAR" | tee -a "$R/steps.txt"

log "wait for the network"
for i in $(seq 1 30); do
  # Not with ping: GitHub's machines do not let it out, and the wait always ran to its end.
  if timeout 20 adb shell dumpsys connectivity 2>/dev/null | grep -q "&VALIDATED"; then echo "network ready after $i tries" | tee -a "$R/steps.txt"; break; fi
  sleep 3
done
adb logcat -c

# QUICK=true: only the steps for the switch, the live channels and the media buttons.
if [ "${QUICK:-}" != "true" ]; then
log "1. open on the car screen with the test video"
adb shell am start --display "$CAR" -n $PKG/.MainActivity -d "https://et-tube.pages.dev/test.html" | tee -a "$R/steps.txt"
sleep 30
shot 1-started; acts 1-started; jlog 1-started

log "2. power button pressed: the phone must come back by itself and the video go on"
adb shell input keyevent 26
sleep 2;  awake "2s after power"
sleep 10; awake "12s after power"
sleep 25; awake "37s after power"
shot 2-after-power; acts 2-after-power; jlog 2-after-power

log "3. power button three more times, ten seconds apart"
for i in 1 2 3; do adb shell input keyevent 26; sleep 10; awake "press $i +10s"; done
sleep 15
shot 3-after-presses; acts 3-after-presses; jlog 3-after-presses

log "4. with a PIN lock on the phone"
adb shell locksettings set-pin 1234 | tee -a "$R/steps.txt"
adb shell input keyevent 26
sleep 12; awake "locked phone, 12s after power"
sleep 25
shot 4-locked; acts 4-locked; jlog 4-locked
adb shell dumpsys window | grep -E "mShowingLockscreen|isKeyguardShowing|KeyguardShowing=|mDreamingLockscreen" | head -5 >> "$R/steps.txt"
adb shell locksettings clear --old 1234 | tee -a "$R/steps.txt"
adb shell input keyevent 224; adb shell wm dismiss-keyguard; sleep 5

log "5. long press on the black screen: the phone is given back, and may sleep again"
adb shell input swipe 540 1700 540 1700 1500
sleep 6
shot 5-dim-closed; acts 5-dim-closed
adb shell input keyevent 26
sleep 12; awake "after giving the phone back, 12s after power"
jlog 5-dim-closed
adb shell input keyevent 224; adb shell wm dismiss-keyguard; sleep 4

log "6. the real site on the car screen"
adb shell am force-stop $PKG
adb logcat -c
adb shell am start --display "$CAR" -n $PKG/.MainActivity -d "https://m.youtube.com/watch?v=aqz-KE-bpKQ" | tee -a "$R/steps.txt"
sleep 40
shot 6-youtube; acts 6-youtube; jlog 6-youtube

log "7. on the phone itself (no car screen): no black screen, and power really sleeps"
adb shell am force-stop $PKG
adb logcat -c
adb shell am start -n $PKG/.MainActivity -d "https://et-tube.pages.dev/test.html" | tee -a "$R/steps.txt"
sleep 25
shot 7-phone-only; acts 7-phone-only
adb shell input keyevent 26
sleep 12; awake "phone only, 12s after power"
jlog 7-phone-only

fi
export UI_DIR="$R"
UI() { python3 tools/ui.py "$@" | tee -a "$R/steps.txt"; }

# What the car's own music card and the phone's notification are given: the channel's name, a picture.
card() { echo "music card, $1:" | tee -a "$R/steps.txt"; timeout 20 adb shell dumpsys media_session 2>/dev/null | grep -A16 "ETTube" | grep -E "metadata:|state=PlaybackState" | head -3 | tr -d '\r' | tee -a "$R/steps.txt"; }
log "7a. another app takes the car screen (the navigation): the sound must go on"
adb shell input keyevent 224; adb shell wm dismiss-keyguard; sleep 2
adb shell am force-stop $PKG
adb logcat -c
# A real channel with sound: a silent video is always paused by the system once hidden.
adb shell am start --display "$CAR" -n $PKG/.MainActivity -d "https://et-tube.pages.dev/live.html?play=Euronews" | tee -a "$R/steps.txt"
sleep 35
acts 7a-before
card "channel playing"
adb shell am start --display "$CAR" -n com.android.settings/.Settings 2>&1 | tail -2 | tee -a "$R/steps.txt"
sleep 4
adb shell am start --display "$CAR" -a android.intent.action.MAIN -c android.intent.category.SECONDARY_HOME 2>&1 | tail -2 | tee -a "$R/steps.txt"
sleep 45
shot 7a-other-app; acts 7a-other-app
adb shell dumpsys activity services $PKG | grep -E "ServiceRecord|isForeground|foregroundId" | head -4 | tee -a "$R/steps.txt"
echo "pause then play with the media button, in the background" | tee -a "$R/steps.txt"
adb shell input keyevent 127; sleep 8
adb shell input keyevent 126; sleep 12
echo "next channel with the media button, in the background" | tee -a "$R/steps.txt"
adb shell input keyevent 87; sleep 25
card "after the next channel"
echo "back to the app on the car screen" | tee -a "$R/steps.txt"
adb shell am start --display "$CAR" -n $PKG/.MainActivity | tee -a "$R/steps.txt"
sleep 12; shot 7a-back; acts 7a-back
adb shell am start --display "$CAR" -n com.android.settings/.Settings 2>&1 | tail -1 | tee -a "$R/steps.txt"
sleep 15
echo "car disconnected (its screen removed): the sound must stop" | tee -a "$R/steps.txt"
adb shell settings put global overlay_display_devices null
sleep 35
adb shell dumpsys activity services $PKG | grep -E "PlaybackService" | head -2 | tee -a "$R/steps.txt"
echo "(no PlaybackService line above = the sound service is off, as it should be)" | tee -a "$R/steps.txt"
jlog 7a-background

log "7d. on the phone itself: the music goes on with another app in front, and with the screen off"
adb shell input keyevent 224; adb shell wm dismiss-keyguard; sleep 2
adb shell am force-stop $PKG
adb logcat -c
adb shell am start -n $PKG/.MainActivity -d "https://et-tube.pages.dev/live.html?play=Euronews" | tee -a "$R/steps.txt"
sleep 35
echo "home button: another screen in front" | tee -a "$R/steps.txt"
adb shell input keyevent 3
sleep 40
adb shell dumpsys activity services $PKG | grep -E "PlaybackService|isForeground" | head -3 | tee -a "$R/steps.txt"
adb shell dumpsys notification --noredact 2>/dev/null | grep -E "pkg=$PKG" | head -2 | tee -a "$R/steps.txt"
echo "screen off" | tee -a "$R/steps.txt"
adb shell input keyevent 26
sleep 5; awake "phone, 5s after power"
sleep 55; awake "phone, 60s after power"
echo "media buttons with the screen off, the way a headset or a car sends them: next, pause, play" | tee -a "$R/steps.txt"
adb shell cmd media_session dispatch next 2>&1 | tail -1 | tee -a "$R/steps.txt"; sleep 25
adb shell cmd media_session dispatch pause 2>&1 | tail -1 | tee -a "$R/steps.txt"; sleep 8
adb shell cmd media_session dispatch play 2>&1 | tail -1 | tee -a "$R/steps.txt"; sleep 15
echo "the same as plain key presses: next" | tee -a "$R/steps.txt"
adb shell input keyevent 87; sleep 20
adb shell input keyevent 224; adb shell wm dismiss-keyguard; sleep 3
echo "back to the app" | tee -a "$R/steps.txt"
adb shell am start -n $PKG/.MainActivity | tee -a "$R/steps.txt"
sleep 12; shot 7d-back
echo "paused by the owner, then home: nothing must go on" | tee -a "$R/steps.txt"
adb shell input keyevent 127; sleep 4
adb shell input keyevent 3; sleep 15
adb shell dumpsys activity services $PKG | grep -E "PlaybackService|isForeground" | head -3 | tee -a "$R/steps.txt"
echo "(no PlaybackService line above = the service is off, as it should be)" | tee -a "$R/steps.txt"
jlog 7d-phone-background

log "7b. the switch, a live channel, and the media buttons (steering wheel)"
# The stand-in car screen is drawn over the top of the phone and swallows taps there: remove it.
adb shell settings put global overlay_display_devices null
sleep 5
adb shell input keyevent 224; adb shell wm dismiss-keyguard; sleep 2
adb shell am force-stop $PKG
adb logcat -c
adb shell am start -n $PKG/.MainActivity | tee -a "$R/steps.txt"
sleep 20
UI dump l1-home
shot l1-home
UI tapclass '^טלוויזיה$' TextView
sleep 12
UI dump l2-list
shot l2-list
UI tap '^Français$'; sleep 2
UI tap 'CNEWS'
sleep 25; shot l3-channel
echo "full screen on the phone itself: the clock bar and the buttons bar must be hidden (see l3-channel.png)" | tee -a "$R/steps.txt"
adb logcat -d -s ETTube:I 2>/dev/null | grep -E "full screen|phone bars" | tail -4 | tr -d '\r' | tee -a "$R/steps.txt"
adb shell dumpsys window 2>/dev/null | grep -oE "type=(statusBars|navigationBars)[^}]*visible=(true|false)" | sed -E 's/ frame=[^ ]*//' | sort -u | head -6 | tr -d '\r' | tee -a "$R/steps.txt"
adb shell dumpsys media_session | grep -E "ETTube|state=PlaybackState|active=" | head -8 | tee -a "$R/steps.txt"
adb shell input keyevent 87; sleep 20; shot l4-next
adb shell input keyevent 88; sleep 15; shot l5-previous
adb shell input keyevent 85; sleep 4; adb shell input keyevent 85; sleep 4
adb shell input keyevent 4; sleep 2
adb shell input swipe 400 1100 400 500 400; sleep 2
UI tap 'Euronews'
sleep 25; shot l6-euronews
adb shell input keyevent 4; sleep 2
UI tapclass '^מוזיקה$' TextView; sleep 12; shot l6b-music
UI tapclass '^הספרייה$' TextView; sleep 12; shot l6d-library
UI tapclass '^בית$' TextView; sleep 8; shot l6c-home
UI tapclass '^YouTube$' TextView
sleep 12
UI dump l7-back-to-youtube
jlog 7b-live

log "7c. YouTube: a song, then the next button"
adb shell am force-stop $PKG
adb logcat -c
adb shell am start -n $PKG/.MainActivity -d "https://m.youtube.com/watch?v=kJQP7kiw5Fk" | tee -a "$R/steps.txt"
sleep 35; shot l8-song
adb shell input keyevent 87; sleep 20; shot l9-next-song
jlog 7c-youtube-next

if [ "${QUICK:-}" != "true" ]; then
log "8. update from inside the app (a test file that always says: newer)"
adb shell input keyevent 224; adb shell wm dismiss-keyguard; sleep 2
adb shell am force-stop $PKG
adb logcat -c
BEFORE=$(adb shell dumpsys package $PKG | grep -m1 lastUpdateTime | tr -d '\r ')
adb shell am start -n $PKG/.MainActivity --es ettube_update_info "https://et-tube.pages.dev/test-update.json" | tee -a "$R/steps.txt"
sleep 15
UI dump u1-offer
UI tap '^עדכן$'
sleep 6
UI dump u2-permission
UI tap 'allow from this source' || UI tap 'allow'
sleep 2
adb shell input keyevent 4
sleep 25
UI dump u3-confirm
UI tap '^update$' || UI tap '^install$'
sleep 25
UI dump u4-after
AFTER=$(adb shell dumpsys package $PKG | grep -m1 lastUpdateTime | tr -d '\r ')
echo "installed before: $BEFORE" | tee -a "$R/steps.txt"
echo "installed after:  $AFTER" | tee -a "$R/steps.txt"
[ "$BEFORE" != "$AFTER" ] && echo "UPDATE INSTALLED" | tee -a "$R/steps.txt" || echo "UPDATE NOT INSTALLED" | tee -a "$R/steps.txt"
jlog 8-update

log "9. Google sign-in page inside the app: does Google accept this app as a browser"
adb shell am force-stop $PKG
adb logcat -c
adb shell "am start -n $PKG/.MainActivity -d 'https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fm.youtube.com%2F'" | tee -a "$R/steps.txt"
sleep 25
UI dump g1-signin
# A made-up address, never a real account: only to reach the step where Google checks the browser.
UI tap 'email or phone' && sleep 1 && adb shell input text "et.tube.lab.check.$RANDOM@gmail.com"
sleep 1
UI tap '^next$'
sleep 15
UI dump g2-after-next
jlog 9-signin
fi

adb logcat -d -t 4000 2>/dev/null | grep -iE "AndroidRuntime|FATAL EXCEPTION|ettube.*(denied|not allowed|SecurityException)" | tail -80 > "$R/problems.txt" || true
log "done"
exit 0
