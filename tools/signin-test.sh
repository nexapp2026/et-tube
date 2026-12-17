#!/usr/bin/env bash
# Runs on the CI emulator ("[signin-test]" in the commit message): signing in to YouTube must offer the
# accounts already on the phone, and open Google's page with the chosen address filled in.
# The accounts are made up (module fakecall) and no password is ever typed.
set -u
PKG=com.nexapp.ettube
R=report
mkdir -p "$R"
export UI_DIR="$R"
log() { echo "=== $*" | tee -a "$R/steps.txt"; }
say() { echo "$*" | tee -a "$R/steps.txt"; }
UI() { python3 tools/ui.py "$@" | tee -a "$R/steps.txt"; return "${PIPESTATUS[0]}"; }
has() { if grep -q "$2" "$R/$1.xml"; then say "PASS $1: $3"; else say "FAIL $1: $3"; fi; }
hasnot() { if grep -q "$2" "$R/$1.xml"; then say "FAIL $1: $3"; else say "PASS $1: $3"; fi; }
LOGIN="https://accounts.google.com/ServiceLogin?service=youtube&hl=en&continue=https%3A%2F%2Fm.youtube.com%2F"

log "install"
# The cloud phone's own home screen sometimes hangs and covers everything with its message.
adb shell settings put global hide_error_dialogs 1
sleep 20
adb install -r ET-Tube.apk | tee -a "$R/steps.txt"
adb install -r fakecall-debug.apk | tee -a "$R/steps.txt"
for p in POST_NOTIFICATIONS READ_PHONE_STATE READ_CALL_LOG READ_CONTACTS; do adb shell pm grant $PKG android.permission.$p; done
adb shell dumpsys package com.google.android.webview com.android.webview | grep -m2 versionName | tee -a "$R/steps.txt"
adb shell am broadcast -n com.nexapp.fakecall/.AddAccounts > /dev/null; sleep 5
adb shell dumpsys account | grep -m4 "Account {" | tee -a "$R/steps.txt"
for i in $(seq 1 30); do adb shell "ping -c 1 -W 2 accounts.google.com" 2>/dev/null | grep -q "1 received" && break; sleep 3; done
adb logcat -c

log "1. from YouTube itself: the sign-in button"
adb shell "am start -n $PKG/.MainActivity -d 'https://m.youtube.com/feed/library'" > /dev/null; sleep 30
UI tap '^לא עכשיו$'; sleep 6; UI dump s1-youtube
for i in 1 2 3; do UI tap '^sign in$' && break; sleep 4; done
sleep 12; UI dump s1-list
has s1-list 'lab.one.7731' "the phone's accounts are offered"

log "2. choose the second account"
UI tap 'lab.two.7731'; sleep 2; UI tap '^ok$'; sleep 20; UI tap '^לא עכשיו$' && sleep 4; UI dump s2-google
has s2-google 'lab.two.7731' "Google's page has the chosen address"

log "3. next: Google looks the address up (it does not exist), and does not refuse the app"
UI tap '^next$'; sleep 15; UI dump s3-next
has s3-next "find your Google Account\|Enter your password" "Google answered about the address"
hasnot s3-next 'may not be secure' "the app is accepted as a browser"

log "4. straight to the sign-in page, closed without choosing: the page to type in"
adb shell am force-stop $PKG
adb shell "am start -n $PKG/.MainActivity -d '$LOGIN'" > /dev/null; sleep 20; UI dump s4-list
has s4-list 'lab.one.7731' "offered again"
adb shell input keyevent 4; sleep 12; UI tap '^לא עכשיו$'; sleep 5; UI dump s4-typed
hasnot s4-typed 'lab.one.7731' "list gone"
has s4-typed 'accounts.google\|Email or phone\|Create account' "Google's own page is there"

adb logcat -d -s ETTube:I FakeAccounts:I > "$R/journal-signin.txt" 2>/dev/null || true
adb logcat -d 2>/dev/null | grep -E "FATAL EXCEPTION|WindowLeaked|AndroidRuntime: (java|	at|Caused)" | tail -60 > "$R/problems.txt" || true
grep "sign in" "$R/journal-signin.txt" | tee -a "$R/steps.txt"
log "done"
exit 0
