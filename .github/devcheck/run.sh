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
    t=(n.get('text') or '')+'|'+(n.get('content-desc') or '')
    if n.get('text')==want or n.get('content-desc')==want or (want.startswith('~') and want[1:].lower() in t.lower()):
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
# Paragraph editing on a real page
adb shell am start -W -a android.intent.action.VIEW -d file:///sdcard/Download/sample.pdf -t application/pdf -n $pkg/.MainActivity; sleep 4
tap_text Edit; sleep 1; shot 16-edit-tools
tap_text "Edit text"; sleep 1
adb shell input tap 400 420; sleep 2; shot 17-edit-paragraph
adb shell input keyevent KEYCODE_MOVE_END; adb shell input text "%sEXTRA%sWORDS%sADDED%sTO%sTEST%sREFLOW"; sleep 1
tap_text Replace; sleep 3; shot 18-after-edit
tap_text Done; sleep 1
# Forms: find blanks
tap_text "Fill & sign"; sleep 1; tap_text Forms; sleep 1; shot 19-forms
tap_text "Find blanks"; sleep 3; shot 20-blanks; tap_text "Add fields"; sleep 3; shot 21-fields-added
tap_text Done; sleep 1
# Find and redact
tap_text Annotate; sleep 1; tap_text "Find and redact"; sleep 2; shot 22-redact-dialog
tap_text Find; sleep 4; shot 23-redact-marked
tap_text Done; sleep 1
# Version history from the menu
tap_text "More options"; sleep 1; tap_text "Version history"; sleep 3; shot 24-versions
adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_BACK; sleep 1
# Vault set-up
adb shell am start -W -n $pkg/.MainActivity; sleep 2
adb shell input keyevent KEYCODE_BACK; sleep 1
tap_text Files; sleep 2
adb shell input swipe 900 240 100 240 300; sleep 1; tap_text Vault; sleep 1; shot 25-vault
tap_text "Set up the vault"; sleep 2; shot 26-vault-setup
tap_text "~New PIN"; adb shell input text 482916; tap_text "~Type it again"; adb shell input text 482916; sleep 1; shot 27-pin-entered
tap_text Save; sleep 8; shot 28-vault-open
adb logcat -d > "$out/logcat.txt"
grep -n -A30 "FATAL EXCEPTION" "$out/logcat.txt" > "$out/crashes.txt" || echo "No crashes" > "$out/crashes.txt"
echo "sdk $sdk" >> "$out/crashes.txt"
