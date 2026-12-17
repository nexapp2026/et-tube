#!/usr/bin/env bash
# Runs on the CI emulator ("[update-test]" in the commit message): the update question only.
# It must come back at every return to the app until the update is installed, and the install must work.
set -u
PKG=com.nexapp.ettube
R=report
mkdir -p "$R"
export UI_DIR="$R"
log() { echo "=== $*" | tee -a "$R/steps.txt"; }
UI() { python3 tools/ui.py "$@" | tee -a "$R/steps.txt"; return "${PIPESTATUS[0]}"; }
home() { adb shell input keyevent 3; sleep 4; }
open_app() { adb shell am start -n $PKG/.MainActivity "$@" > /dev/null; sleep 12; }
asked() {
  UI dump "$1"
  grep -q 'text="עדכן"' "$R/$1.xml" && echo "PASS $1: asked" | tee -a "$R/steps.txt" || echo "FAIL $1: not asked" | tee -a "$R/steps.txt"
}
stamp() { adb shell dumpsys package $PKG | grep -m1 lastUpdateTime | tr -d '\r '; }

log "install"
adb install -r ET-Tube.apk | tee -a "$R/steps.txt"
for p in POST_NOTIFICATIONS READ_PHONE_STATE READ_CALL_LOG READ_CONTACTS; do adb shell pm grant $PKG android.permission.$p; done
adb shell dumpsys package $PKG | grep -m1 versionName | tee -a "$R/steps.txt"
for i in $(seq 1 30); do adb shell "ping -c 1 -W 2 et-tube.pages.dev" 2>/dev/null | grep -q "1 received" && break; sleep 3; done
adb logcat -c

log "1. first opening: asked"
open_app --es ettube_update_info "https://et-tube.pages.dev/test-update.json"; sleep 8; asked u1-first
log "2. 'later', leave, come back: asked again"
UI tap '^אחר כך$'; home; open_app; asked u2-after-later
log "3. ignored, leave, come back: asked, one question only"
home; open_app; asked u3-after-ignoring
UI tap '^אחר כך$'; sleep 2; UI dump u3b-after-one-tap
grep -q 'text="עדכן"' "$R/u3b-after-one-tap.xml" && echo "FAIL u3b: a second question underneath" | tee -a "$R/steps.txt" || echo "PASS u3b: only one question" | tee -a "$R/steps.txt"
log "4. closed with the back key, opened again: asked"
adb shell input keyevent 4; sleep 3; home; open_app; asked u4-after-back

log "5. update, Android's question refused, come back: asked again"
UI tap '^עדכן$'; sleep 6; UI dump u5-permission
UI tap 'allow from this source' || UI tap 'allow'; sleep 2
adb shell input keyevent 4; sleep 15; UI dump u5-confirm
UI tap '^cancel$'; sleep 8; home; open_app; asked u5-after-refusing

log "6. update for real"
BEFORE=$(stamp)
UI tap '^עדכן$'; sleep 15; UI dump u6-confirm
UI tap '^update$' || UI tap '^install$'; sleep 25; UI dump u6-after
AFTER=$(stamp)
echo "before $BEFORE / after $AFTER" | tee -a "$R/steps.txt"
[ "$BEFORE" != "$AFTER" ] && echo "PASS u6: installed" | tee -a "$R/steps.txt" || echo "FAIL u6: not installed" | tee -a "$R/steps.txt"

log "7. the newest version is there: not asked"
adb shell am force-stop $PKG; open_app; UI dump u7-newest
grep -q 'text="עדכן"' "$R/u7-newest.xml" && echo "FAIL u7: still asked" | tee -a "$R/steps.txt" || echo "PASS u7: quiet" | tee -a "$R/steps.txt"

adb logcat -d -s ETTube:I > "$R/journal-update.txt" 2>/dev/null || true
adb logcat -d 2>/dev/null | grep -E "AndroidRuntime|FATAL EXCEPTION|WindowLeaked" | tail -60 > "$R/problems.txt" || true
log "done"
exit 0
