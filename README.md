# Fotoabgleich

Werbefreie Android-App, die neue Fotos und Videos vom Handy auf ein NAS kopiert. Sie löscht nie etwas, weder auf dem Handy noch auf dem NAS.

## Aufbau
| Ordner | Inhalt |
|---|---|
| `kern/` | Abgleichlogik ohne Android und ohne SMB |
| `smb/` | Zugriff auf das NAS über SMB 2 und SMB 3 |
| `app/` | Android-App: Fotozugriff, Datenbank, Zeitplan, Bedienung |
| `testserver/` | Samba als Ersatz für das NAS und ein nachgeahmtes WLAN |
| `tools/` | Prüfungen für Release und Emulator |
| `messapp/` | Abgeschlossener Messversuch, eigenes Gradle-Projekt |
| `need/`, `system-requirement/`, `decision/`, `package/` | Anforderungen in ReqSeq |

So schützt die App vorhandene Dateien:
- Jede Datei entsteht auf dem NAS zuerst im Ordner `.fotoabgleich/teile`. Die App liest sie zurück, vergleicht die SHA-256 und gibt ihr erst dann den endgültigen Namen.
- Ersetzt wird nur, was die App selbst abgelegt hat. Die bisherige Fassung bleibt in `.fotoabgleich/ersetzte-fassungen`.
- Die Schnittstelle zum Handy kann nur lesen, die zum NAS nur eigene Teildateien löschen.

## Bauen und testen
Nötig sind JDK 21 und für `app/` das Android-SDK (`ANDROID_HOME`). Ohne SDK lassen sich `kern` und `smb` trotzdem bauen.

```bash
./gradlew :kern:test
sudo testserver/start.sh /tmp/nas 4460
SMB_PORT=4460 SMB_DATEN=/tmp/nas ./gradlew :smb:test
./gradlew :app:testDebugUnitTest :app:assembleRelease
tools/pruefe-release.sh app/build/outputs/apk/release/app-release-unsigned.apk   # mit Schlüssel: app-release.apk
```

Das Tempo in einem nachgeahmten WLAN zeigt `TempoTest`: `python3 testserver/wlan.py 4470 4460 4 60` starten und zusätzlich `SMB_WLAN_PORT=4470` setzen. Die CI prüft die App außerdem auf Android 14 und Android 17 im Emulator (`tools/emulator.sh`).

## Umgebungsvariablen
| Name | Bedeutung |
|---|---|
| `SMB_PORT`, `SMB_DATEN` | Erster Port und Arbeitsordner aus `testserver/start.sh` |
| `SMB_WLAN_PORT` | Port von `testserver/wlan.py`, nur für `TempoTest` |
| `BILDER_ORDNER` | Dorthin schreibt `OberflaecheTest` Bilder aller Ansichten |
| `APP_KEYSTORE`, `APP_KEYSTORE_PASSWORT` | Signaturschlüssel der App, Alias `fotoabgleich`. Er liegt außerhalb des Repositorys |

## Oberfläche
Farben, Schrift, Symbole und die Strecke vom Handy zum NAS stehen in `app/src/main/kotlin/de/fotoabgleich/app/ui/Aussehen.kt`. Die Schrift Schibsted Grotesk liegt samt ihrer Lizenz (SIL Open Font License 1.1) in `app/src/main/res`.

Jede ausgelieferte Version braucht einen höheren `versionCode` in `app/build.gradle.kts` und denselben Schlüssel, sonst lehnt Android das Update ab.
