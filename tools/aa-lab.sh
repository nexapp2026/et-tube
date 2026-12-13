#!/usr/bin/env bash
# Lab notes from a real Android Auto on the emulator. Everything seen goes into ./lab.
set -u
STAGE="${1:-explore}"
L=lab
mkdir -p "$L"
GH=com.google.android.projection.gearhead
say() { echo "=== $*" | tee -a "$L/steps.txt"; }
shot() { adb exec-out screencap -p > "$L/$1.png" 2>/dev/null || true; }
ui() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb exec-out cat /sdcard/ui.xml > "$L/$1.xml" 2>/dev/null || true; }
texts() { python3 - "$L/$1.xml" <<'PY' 2>/dev/null | tee -a "$L/steps.txt"
import re,sys
s=open(sys.argv[1],encoding='utf-8',errors='ignore').read()
out=[]
for m in re.finditer(r'<node [^>]*?text="([^"]*)"[^>]*?content-desc="([^"]*)"[^>]*?bounds="([^"]*)"', s):
    t=(m.group(1) or m.group(2)).strip()
    if t: out.append(f'{t} {m.group(3)}')
print('  | '+'\n  | '.join(out[:40]))
PY
}

say "android $(adb shell getprop ro.build.version.release | tr -d '\r') api $(adb shell getprop ro.build.version.sdk | tr -d '\r') $(adb shell getprop ro.product.model | tr -d '\r')"
adb shell pm list packages | grep -E "gearhead|android.gms|googlequicksearchbox|apps.maps|vending|webview|chrome" | tr -d '\r' | tee -a "$L/steps.txt"
adb shell dumpsys package $GH | grep -E "versionName|versionCode|codePath|firstInstallTime|flags=" | head -8 | tee -a "$L/steps.txt"
adb shell dumpsys package $GH > "$L/gearhead-package.txt" 2>&1
grep -nE "android.intent.action.MAIN|CAR_|Settings|settings" "$L/gearhead-package.txt" | head -40 > "$L/gearhead-entry-points.txt"

say "can the newest Android Auto be fetched without a store account?"
for u in \
  "https://d.apkpure.com/b/APK/$GH?version=latest" \
  "https://d.apkpure.net/b/APK/$GH?version=latest" \
  "https://d.apkpure.com/b/XAPK/$GH?version=latest" ; do
  f="$L/aa-$(echo "$u" | md5sum | cut -c1-6).bin"
  code=$(curl -s -L -A "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/131 Mobile Safari/537.36" -o "$f" -w "%{http_code} %{size_download} %{content_type}" "$u")
  echo "$u -> $code $(file -b "$f" | cut -c1-60)" | tee -a "$L/steps.txt"
done
ls -la "$L" | tee -a "$L/steps.txt"

say "open Android Auto's settings"
adb shell am start -a android.settings.SETTINGS >/dev/null 2>&1; sleep 3
adb shell am start -n $GH/com.google.android.projection.gearhead.companion.settings.DefaultSettingsActivity 2>&1 | tail -2 | tee -a "$L/steps.txt"
sleep 6; shot aa-1; ui aa-1; texts aa-1
adb shell monkey -p $GH -c android.intent.category.LAUNCHER 1 2>&1 | tail -2 | tee -a "$L/steps.txt"
sleep 6; shot aa-2; ui aa-2; texts aa-2
adb shell dumpsys activity activities | grep -E "topResumedActivity" | head -3 | tee -a "$L/steps.txt"

say "desktop head unit starts?"
DHU=$(find dhu -name desktop-head-unit -type f | head -1)
echo "dhu binary: $DHU" | tee -a "$L/steps.txt"
ldd "$DHU" 2>&1 | grep -i "not found" | tee -a "$L/steps.txt"
adb forward tcp:5277 tcp:5277
( cd "$(dirname "$DHU")" && timeout 25 xvfb-run -a -s "-screen 0 1920x1080x24" ./desktop-head-unit > "$OLDPWD/$L/dhu-out.txt" 2>&1 )
tail -15 "$L/dhu-out.txt" | tee -a "$L/steps.txt"
say "done ($STAGE)"
rm -f "$L"/*.bin.tmp
# The downloaded store files are large and are not ours to redistribute: keep only their sizes.
ls -la "$L"/aa-*.bin 2>/dev/null >> "$L/steps.txt"; rm -f "$L"/aa-*.bin
exit 0
