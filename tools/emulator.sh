#!/bin/bash
# Prüft die App auf einem echten Android im Emulator gegen Samba auf demselben Rechner.
# Aufruf: emulator.sh <Android-Abbild, zum Beispiel android-37.0>
# Erwartet: ANDROID_HOME, Zugriff auf /dev/kvm, Samba aus testserver/start.sh mit LAUSCHE=alle auf SMB_PORT,
# dazu app-v1.apk, app-v2.apk (Release-Builds) und test.apk im Ordner APKS.
set -euo pipefail
ABBILD="system-images;$1;default;x86_64"
SDK="$ANDROID_HOME"; BIN="$SDK/cmdline-tools/latest/bin"
ERGEBNIS=${ERGEBNIS:-/tmp/emulator-ergebnis}; mkdir -p "$ERGEBNIS"
# Android lässt Tests nur zu, wenn App und Test denselben Schlüssel tragen. Dieser hier gilt nur für diesen Lauf.
KS=$(mktemp -u); keytool -genkeypair -keystore "$KS" -alias lauf -keyalg RSA -dname CN=Test -storepass nur-fuer-tests 2> /dev/null
for a in app-v1 app-v2 test; do "$(ls -d "$SDK"/build-tools/* | tail -1)/apksigner" sign --ks "$KS" --ks-pass pass:nur-fuer-tests --out "$ERGEBNIS/$a.apk" "$APKS/$a.apk"; done; APKS=$ERGEBNIS
set +o pipefail; yes | "$BIN/sdkmanager" --install "$ABBILD" emulator platform-tools > /dev/null; set -o pipefail
echo no | "$BIN/avdmanager" create avd -n pruefung -k "$ABBILD" -d pixel_6 --force > /dev/null
# avdmanager und Emulator suchen das Gerät je nach Umgebung an verschiedenen Orten, und die Datenpartition ist mit 10 GB unnötig groß.
AVD=$(find "$HOME" "${XDG_CONFIG_HOME:-$HOME}" -type d -name pruefung.avd -print -quit 2>/dev/null || true)
export ANDROID_AVD_HOME=$(dirname "$AVD"); echo 'disk.dataPartition.size=4G' >> "$AVD/config.ini"
df -h "$AVD" | tail -1; free -m | sed -n 2p; "$SDK/emulator/emulator" -accel-check || true
"$SDK/emulator/emulator" -avd pruefung -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 3072 > /tmp/emulator.log 2>&1 &
EMU=$!
adb() { "$SDK/platform-tools/adb" "$@"; }
ende() { local c=$?; [ $c = 0 ] || { echo "--- Emulator"; tail -40 /tmp/emulator.log; }; adb emu kill || true; exit $c; }
trap ende EXIT
# Bricht sofort ab, wenn der Emulator nicht mehr läuft, statt die Zeit abzuwarten.
bis=$((SECONDS + 600))
until [ "$(timeout 10 "$SDK/platform-tools/adb" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do
  kill -0 $EMU 2>/dev/null || { echo "Der Emulator ist beendet" >&2; exit 1; }
  [ $SECONDS -lt $bis ] || { echo "Android startet nicht" >&2; adb devices; exit 1; }
  sleep 2
done
echo "Android läuft nach $SECONDS Sekunden"
adb shell input keyevent 82
adb shell svc wifi enable
for _ in $(seq 60); do adb shell dumpsys wifi 2>/dev/null | grep -q 'mWifiInfo.*COMPLETED' && break; sleep 1; done

teste() { # weitere Argumente für am instrument
  adb shell am instrument -w -r "$@" -e port "$SMB_PORT" de.fotoabgleich.app.test/androidx.test.runner.AndroidJUnitRunner | tee -a "$ERGEBNIS/alles.txt" | tee /tmp/lauf.txt | grep -vE '^INSTRUMENTATION_STATUS: (id|numtests|stream|current|class)=' || true
  # am instrument endet auch bei Fehlern mit 0.
  grep -q '^INSTRUMENTATION_CODE: -1' /tmp/lauf.txt && grep -q '^OK (' /tmp/lauf.txt && ! grep -q 'STATUS_CODE: -[12]' /tmp/lauf.txt
}
T=de.fotoabgleich.app.GeraetTest
ok=0
adb install "$APKS/app-v1.apk"; adb install "$APKS/test.apk"
teste -e class "$T#t1_fehlendes_Netzrecht_wird_genannt" -e netzrecht nein && teste -e class "$T#t2_Verbindungstest_und_Keystore,$T#t3_Start_von_Hand_ueber_den_Auftragsdienst_samt_Aufnahmeort,$T#t4_Zeitplan_findet_neue_Fotos_ueber_den_Medienindex,$T#t5_SR_eecc89_AK_ngj2_Foto_und_Video_vom_NAS_stehen_sofort_in_der_Galerie,$T#t6_SR_36c78f_AK_t9gs_auf_dem_NAS_verschobenes_Foto_steht_auch_in_der_Galerie_am_neuen_Platz,$T#t7_SR_3c70f8_AK_qm41_Anstecken_startet_den_Abgleich_einmal" &&
  adb install -r "$APKS/app-v2.apk" && teste -e class "$T#t9_SR_737244_AK_sr15_nach_dem_Update_ist_alles_noch_da" -e nachUpdate ja || ok=1
# Steht auch im Log, damit es ohne Herunterladen lesbar ist.
python3 "$(dirname "$0")/junit.py" "$ERGEBNIS/alles.txt" "$ERGEBNIS/TEST-emulator-$1.xml" && cat "$ERGEBNIS/TEST-emulator-$1.xml"
[ $ok = 0 ] || { adb logcat -d -t 1500 | grep -iE "fotoabgleich|AndroidRuntime|JobScheduler" | tail -150; }
exit $ok
