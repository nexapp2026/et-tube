#!/usr/bin/env bash
# An incoming call while a video is on the second screen (the car): is the caller shown on top?
set -u
PKG=com.nexapp.ettube; R=report; mkdir -p "$R"
shot() { adb exec-out screencap -p > "$R/$1.png"; }
bright() { adb shell dumpsys window windows | grep -A40 "DimActivity" | grep -oE "screenBrightness=[0-9.-]+|sbrt=[0-9.-]+" | head -1; }
adb install -r ET-Tube.apk
for p in POST_NOTIFICATIONS READ_PHONE_STATE READ_CALL_LOG READ_CONTACTS; do adb shell pm grant $PKG android.permission.$p; done
adb shell dumpsys package $PKG | grep -E "READ_(CALL_LOG|PHONE_STATE|CONTACTS): granted" | tee "$R/permissions.txt"
C=content://com.android.contacts
adb shell content insert --uri $C/raw_contacts --bind account_type:n: --bind account_name:n:
ID=$(adb shell content query --uri $C/raw_contacts --projection _id | grep -oE "_id=[0-9]+" | tail -1 | cut -d= -f2)
adb shell content insert --uri $C/data --bind raw_contact_id:i:$ID --bind mimetype:s:vnd.android.cursor.item/name --bind data1:s:TestCaller
adb shell content insert --uri $C/data --bind raw_contact_id:i:$ID --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:0501234567
adb shell settings put global hide_error_dialogs 1
adb shell settings put global overlay_display_devices 1280x550/160; sleep 6
CAR=$(adb shell dumpsys display | grep -oE "mDisplayId=[0-9]+" | cut -d= -f2 | sort -n | tail -1 | tr -d '\r')
adb install -r fakecall-debug.apk; adb shell pm grant com.nexapp.fakecall android.permission.POST_NOTIFICATIONS
adb shell cmd notification allow_listener $PKG/$PKG.CallNotices
adb logcat -c
adb shell am start --display "$CAR" -n $PKG/.MainActivity -d "https://et-tube.pages.dev/live.html?play=Euronews"
sleep 30; adb shell input -d "$CAR" tap 600 270; sleep 4
# The emulator's own frozen home screen: its message is put away.
adb shell input -d 0 tap 302 1233; sleep 3
shot 0-before; echo "before $(bright)" | tee -a "$R/steps.txt"
st() { adb shell dumpsys telephony.registry | grep -m1 -oE "mCallState=[0-9]"; }
# Rings until the emulated phone itself says it is ringing (the first call after a start can get lost).
ring() { for n in 1 2 3; do adb emu gsm call $1; for k in 1 2 3 4 5 6; do sleep 1; [ "$(st)" = "mCallState=1" ] && { echo "$1 rings (try $n, ${k}s)" | tee -a "$R/steps.txt"; return; }; done; echo "$1: try $n, the phone did not ring: $(st)" | tee -a "$R/steps.txt"; adb emu gsm cancel $1; sleep 2; done; }
ring 0501234567; sleep 3; shot 1-contact; echo "ringing $(bright)" | tee -a "$R/steps.txt"
adb emu gsm cancel 0501234567; sleep 8; shot 2-ended; echo "ended $(bright) $(st)" | tee -a "$R/steps.txt"
ring 0529876543; sleep 3; shot 3-unknown
adb emu gsm accept 0529876543; sleep 3; shot 4-answered; echo "answered $(bright) $(st)" | tee -a "$R/steps.txt"
adb emu gsm cancel 0529876543; sleep 15; shot 4b-after
# Calls of an app such as WhatsApp.
fake() { adb shell am broadcast -n com.nexapp.fakecall/.Post --es do "$1" > /dev/null; }
echo "--- app calls" | tee -a "$R/steps.txt"
fake message; sleep 4; shot 6-message
fake new; sleep 4; shot 7-app; echo "app rings $(bright)" | tee -a "$R/steps.txt"
fake talk; sleep 4; shot 8-app-talk; echo "app talk $(bright)" | tee -a "$R/steps.txt"
fake end; sleep 12; echo "app end $(bright)" | tee -a "$R/steps.txt"
fake old; sleep 4; shot 9-app-old; fake end; sleep 4; shot 9b-app-end
# The question on the phone, as the owner will see it.
adb shell am force-stop $PKG; adb shell settings put global overlay_display_devices null; sleep 2
adb shell pm revoke $PKG android.permission.READ_CALL_LOG
adb shell am start -n $PKG/.MainActivity; sleep 12; shot 5-question
adb shell pm grant $PKG android.permission.READ_CALL_LOG; adb shell cmd notification disallow_listener $PKG/$PKG.CallNotices; adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity; sleep 12; shot 5b-question-apps
adb logcat -d -s ETTube:I AndroidRuntime:E > "$R/journal.txt"
grep -E "call:|js video|full screen|FATAL|Exception" "$R/journal.txt"
grep -cE "0501234567|0529876543|TestCaller|AppCaller|SecretMessage" "$R/journal.txt" | sed 's/^/lines with a name or number in the journal: /' | tee -a "$R/steps.txt"
exit 0
