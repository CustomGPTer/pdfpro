#!/usr/bin/env bash
set -euo pipefail
sdk_tools="$ANDROID_HOME/build-tools/36.0.0"
# Create a disposable certificate solely for this emulator. The release key stays private.
keydir=$(mktemp -d)
trap 'rm -rf "$keydir"' EXIT
export PDFPLUS_TEST_KEY_PASSWORD=$(openssl rand -hex 24)
keytool -genkeypair -keystore "$keydir/test.p12" -storetype PKCS12 -alias smoke -keyalg RSA -keysize 2048 -validity 2 -dname 'CN=PDFPlus Emulator' -storepass:env PDFPLUS_TEST_KEY_PASSWORD
adb uninstall uk.jj.pdfpro >/dev/null 2>&1 || true
"$sdk_tools/apksigner" sign --ks "$keydir/test.p12" --ks-pass env:PDFPLUS_TEST_KEY_PASSWORD --key-pass env:PDFPLUS_TEST_KEY_PASSWORD --out "$RUNNER_TEMP/pdfpro-smoke.apk" candidate/app-release-unsigned.apk
adb install -r "$RUNNER_TEMP/pdfpro-smoke.apk"
adb shell am force-stop uk.jj.pdfpro
adb shell am start -W -n uk.jj.pdfpro/.MainActivity
sleep 7
adb shell uiautomator dump /sdcard/pdfpro-release-ui.xml
adb pull /sdcard/pdfpro-release-ui.xml "$RUNNER_TEMP/pdfpro-release-ui.xml"
python3 -c "import os,xml.etree.ElementTree as E; assert any(n.get('text')=='Open PDF' for n in E.parse(os.environ['RUNNER_TEMP']+'/pdfpro-release-ui.xml').iter('node'))"
adb exec-out screencap -p > pdfpro-release-home.png
