#!/usr/bin/env bash
# Runs PDF Pro on an emulator and saves screenshots and any crash log to out/.
set -u
out="$1"; mkdir -p "$out"
pkg=uk.jj.pdfpro
shot() { adb exec-out screencap -p > "$out/$1.png"; }
tap_text() { # taps the first on-screen element whose text or description matches $1
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1
  python3 - "$1" <<'PY'
import re,sys,subprocess,xml.etree.ElementTree as E
want=sys.argv[1]
for n in E.parse('/tmp/ui.xml').iter('node'):
    if n.get('text')==want or n.get('content-desc')==want:
        x0,y0,x1,y1=map(int,re.findall(r'\d+',n.get('bounds'))); subprocess.run(['adb','shell','input','tap',str((x0+x1)//2),str((y0+y1)//2)]); print('tapped',want); break
else: print('not found',want)
PY
}
adb logcat -c
adb install -r app.apk || exit 1
adb push .github/devcheck/sample.pdf /sdcard/Download/sample.pdf
sdk=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
if [ "$sdk" -ge 30 ]; then adb shell appops set $pkg MANAGE_EXTERNAL_STORAGE allow; else adb shell pm grant $pkg android.permission.READ_EXTERNAL_STORAGE; adb shell pm grant $pkg android.permission.WRITE_EXTERNAL_STORAGE; fi
adb shell am start -W -n $pkg/.MainActivity
sleep 0.6; shot 01-opening-early
sleep 0.9; shot 02-opening-mid
sleep 3; shot 03-welcome
tap_text Next; sleep 1; shot 04-welcome-2
tap_text Skip; sleep 2; shot 05-home
tap_text Files; sleep 2; shot 06-files
tap_text Vault; sleep 1; shot 07-vault
tap_text Scan; sleep 2; shot 08-scan
tap_text Tools; sleep 2; shot 09-tools
adb shell input swipe 500 1600 500 500 400; sleep 1; shot 10-tools-more
tap_text Settings; sleep 2; shot 11-settings
adb shell input swipe 500 1600 500 400 400; sleep 1; shot 12-settings-more
adb shell am start -W -a android.intent.action.VIEW -d file:///sdcard/Download/sample.pdf -t application/pdf -n $pkg/.MainActivity
sleep 5; shot 13-reader
adb shell input tap 540 1200; sleep 1; shot 14-reader-bars
adb shell am start -W -n $pkg/.MainActivity -a uk.jj.pdfpro.SCAN; sleep 3; shot 15-scan-shortcut
adb logcat -d > "$out/logcat.txt"
grep -n -A30 "FATAL EXCEPTION" "$out/logcat.txt" > "$out/crashes.txt" || echo "No crashes" > "$out/crashes.txt"
echo "sdk $sdk" >> "$out/crashes.txt"
