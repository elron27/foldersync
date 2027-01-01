# Mess-App

Eine Wegwerf-App für den Messversuch (Schritt 0 im [Projektplan](../docs/projektplan.md)). Sie zeigt, wie schnell ein Abgleich zwischen Handy und NAS über SMB werden kann. Sie ist nicht die spätere Foto-App.

## Was sie misst
- Auflisten und Vergleichen von 20.000 Dateien, dazu ein ganzer Lauf mit 11 neuen Dateien (SR-48495c, SR-ccff15)
- Fotos und Videos getrennt, in beide Richtungen, mit verschiedenen Einstellungen (SR-25fdaf)
- mit und ohne Zurücklesen der Kopie (SR-a14f47)
- ob ein Foto seinen Aufnahmeort behält (SR-4ae884). Den Vergleichswert liefert eine per USB geholte Datei, nicht die App.

Warum mehrere Einstellungen: smbj signiert jedes Paket, auch wenn der Server es nicht verlangt, und rechnet dabei in reinem Java. Außerdem wartet es ohne Zutun nach jedem Block auf die Antwort. Die App misst, wie viel Hardware-Signatur, vorausgeschickte Blöcke und mehrere Verbindungen bringen.

## Schutz der Daten
- Die App schreibt und löscht nur in selbst angelegten Ordnern: `NAS-Messung` auf dem Handy, `messapp-test` auf dem NAS. Beide tragen eine Markerdatei. Fehlt sie, bricht die App ab.
- Originalfotos werden nur gelesen und kopiert.
- Das Passwort liegt verschlüsselt mit einem Schlüssel aus dem Android Keystore und steht in keinem Protokoll.

## Bauen und testen
Nötig sind Java 21 und Samba. Für `:app` kommt das Android-SDK hinzu (`ANDROID_HOME`).

```
sudo testserver/start.sh /tmp/nas 4452 4453
SMB_PORT=4452 SMB_PORT_SIGNIERT=4453 SMB_DATEN=/tmp/nas/daten ./gradlew :core:test
./gradlew :app:testDebugUnitTest :app:assembleRelease
```

Zum Messen nur die Release-Fassung nehmen, Android führt Debug-Apps langsamer aus. Signiert wird sie, wenn `MESSAPP_KEYSTORE` (Pfad) und `MESSAPP_KEYSTORE_PASSWORT` gesetzt sind. Der Schlüssel liegt außerhalb des Repos.

Derselbe Messlauf ohne Handy, mit nachgeahmtem WLAN (4 ms Laufzeit, 60 MB/s):

```
python3 testserver/wlan.py 4460 4452 4 60 &
./gradlew :core:installDist
MESS_PASSWORT=nur-fuer-tests core/build/install/core/bin/core 127.0.0.1 4460 test messtest /tmp/handy
```
