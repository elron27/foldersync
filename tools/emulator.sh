#!/bin/bash
# Prüft die App auf einem echten Android im Emulator gegen Samba auf demselben Rechner.
# Aufruf: emulator.sh <Android-Abbild, zum Beispiel android-37.0>
# Erwartet: ANDROID_HOME, Zugriff auf /dev/kvm, Samba aus testserver/start.sh mit LAUSCHE=alle auf SMB_PORT,
# dazu app-v1.apk, app-v2.apk und test.apk im Ordner APKS.
set -euo pipefail
ABBILD="system-images;$1;default;x86_64"
SDK="$ANDROID_HOME"; BIN="$SDK/cmdline-tools/latest/bin"
set +o pipefail; yes | "$BIN/sdkmanager" --install "$ABBILD" emulator platform-tools > /dev/null; set -o pipefail
echo no | "$BIN/avdmanager" create avd -n pruefung -k "$ABBILD" -d pixel_6 --force > /dev/null
"$SDK/emulator/emulator" -avd pruefung -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 3072 > /tmp/emulator.log 2>&1 &
trap '"$SDK/platform-tools/adb" emu kill || true' EXIT
adb() { "$SDK/platform-tools/adb" "$@"; }
timeout 300 "$SDK/platform-tools/adb" wait-for-device
timeout 300 bash -c "until [ \"\$('$SDK/platform-tools/adb' shell getprop sys.boot_completed | tr -d '\r')\" = 1 ]; do sleep 2; done"
adb shell input keyevent 82
adb shell svc wifi enable
for _ in $(seq 60); do adb shell dumpsys wifi 2>/dev/null | grep -q 'mWifiInfo.*COMPLETED' && break; sleep 1; done

teste() { # weitere Argumente für am instrument
  adb shell am instrument -w -r "$@" -e port "$SMB_PORT" de.fotoabgleich.app.test/androidx.test.runner.AndroidJUnitRunner | tee /tmp/lauf.txt | grep -vE '^INSTRUMENTATION_STATUS: (id|numtests|stream|current|class)=' || true
  # am instrument endet auch bei Fehlern mit 0.
  grep -q '^INSTRUMENTATION_CODE: -1' /tmp/lauf.txt && grep -q '^OK (' /tmp/lauf.txt && ! grep -q 'STATUS_CODE: -[12]' /tmp/lauf.txt
}
T=de.fotoabgleich.app.GeraetTest
ok=0
adb install "$APKS/app-v1.apk"; adb install "$APKS/test.apk"
teste -e class "$T#t1_fehlendes_Netzrecht_wird_genannt" -e netzrecht nein && teste -e class "$T#t2_Verbindungstest_und_Keystore,$T#t3_Start_von_Hand_ueber_den_Auftragsdienst_samt_Aufnahmeort,$T#t4_Zeitplan_findet_neue_Fotos_ueber_den_Medienindex" &&
  adb install -r "$APKS/app-v2.apk" && teste -e class "$T#t9_nach_dem_Update_ist_alles_noch_da" -e nachUpdate ja || ok=1
[ $ok = 0 ] || { adb logcat -d -t 1500 | grep -iE "fotoabgleich|AndroidRuntime|JobScheduler" | tail -150; }
exit $ok
