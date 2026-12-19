#!/usr/bin/env bash
# Runs PDF Pro on an emulator and saves screenshots and any crash log to out/.
set -u
out="$1"; mkdir -p "$out"
pkg=uk.jj.pdfpro
shot() { adb exec-out screencap -p > "$out/$1.png"; }
tap_text() { # taps the first on-screen element whose text or description matches $1
  rm -f /tmp/ui.xml; for t in 1 2 3 4 5; do adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1 && break; sleep 1; done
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
calm() { # dismisses a system "isn't responding" box if one is showing
  for i in 1 2 3; do adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1
    grep -q "responding" /tmp/ui.xml || return 0; tap_text Wait; sleep 2; done
}
tap_row() { # $1 = button to find, $2 = a button known to be in the same sideways-scrolling row
  for i in 1 2 3 4 5 6 7 8; do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1
    if grep -q "text=\"$1\"" /tmp/ui.xml; then tap_text "$1"; return; fi
    y=$(python3 -c "
import re,xml.etree.ElementTree as E
for n in E.parse('/tmp/ui.xml').iter('node'):
    if n.get('text')=='$2' or n.get('text')=='$1' or n.get('content-desc')=='$2':
        b=list(map(int,re.findall(r'\d+',n.get('bounds')))); print((b[1]+b[3])//2); break")
    [ -n "$y" ] || { echo "row not found $2"; return; }
    adb shell input swipe 900 $y 200 $y 400; sleep 1
  done; echo "not found $1"
}
sleep 20; calm
adb logcat -G 16M; adb logcat -c
adb install -r app.apk || exit 1
adb push .github/devcheck/sample.pdf /sdcard/Download/sample.pdf
sdk=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
if [ "$sdk" -ge 30 ]; then adb shell appops set $pkg MANAGE_EXTERNAL_STORAGE allow; else adb shell pm grant $pkg android.permission.READ_EXTERNAL_STORAGE; adb shell pm grant $pkg android.permission.WRITE_EXTERNAL_STORAGE; fi
calm; adb shell am start -W -n $pkg/.MainActivity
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
# Paragraph editing on a real page (bars are showing on a fresh open)
tap_text Edit; sleep 1; shot 14-edit-tools
tap_text "Edit text"; sleep 1
adb shell input tap 400 345; sleep 3; shot 15-edit-paragraph
adb shell input keyevent KEYCODE_MOVE_END; adb shell input text "%sEXTRA%sWORDS%sADDED%sTO%sTEST%sTHE%sREFLOW"; sleep 1; shot 16-typed
tap_text Replace; sleep 4; shot 17-after-edit
tap_text Done; sleep 1
# Forms: find blanks
tap_text Forms; sleep 1; shot 18-forms
tap_row "Find blanks" "Text field"; sleep 3; shot 19-blanks; tap_text "Add fields"; sleep 3; shot 20-fields-added
tap_text Done; sleep 1
# Find and redact
tap_text Annotate; sleep 1; shot 21-annotate; tap_row "Find and redact" "Highlight"; sleep 2; shot 22-redact-dialog
tap_text Find; sleep 5; shot 23-redact-marked
tap_text Done; sleep 1
# Version history from the menu (save first so a version exists)
adb shell input tap 1013 133; sleep 1; shot 24-menu; tap_text Save; sleep 4; shot 24b-saved
adb shell input tap 1013 133; sleep 1; tap_text "Version history"; sleep 3; shot 25-versions
tap_text Close; sleep 1
# Vault set-up from the Files tab
adb shell input keyevent KEYCODE_BACK; sleep 2; shot 26-back-home
tap_text Files; sleep 2
tap_row Vault Favourites; sleep 1; shot 27-vault
tap_text "Set up the vault"; sleep 2; shot 28-vault-setup
tap_text "~New PIN"; sleep 1; adb shell input text 482916; tap_text "~Type it again"; sleep 1; adb shell input text 482916; sleep 1; adb shell dumpsys input_method | grep -q "mInputShown=true" && adb shell input keyevent KEYCODE_BACK; sleep 1; shot 29-pin-entered
tap_text Save; sleep 10; shot 30-vault-open
adb shell am start -W -n $pkg/.MainActivity -a uk.jj.pdfpro.SCAN; sleep 3; shot 31-scan-shortcut
adb logcat -d > "$out/logcat.txt"
grep -n -A30 "FATAL EXCEPTION" "$out/logcat.txt" > "$out/crashes.txt" || echo "No crashes" > "$out/crashes.txt"
echo "sdk $sdk" >> "$out/crashes.txt"
