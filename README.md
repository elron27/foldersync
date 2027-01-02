# Fotoabgleich

Werbefreie Android-App, die neue Fotos und Videos zwischen Handy und NAS kopiert: vom Handy zum NAS, vom NAS zum Handy oder in beide Richtungen. Löschungen überträgt sie nur, wenn das für ein Ordnerpaar eingeschaltet ist. Ab Werk ist es aus.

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
- Jede Datei entsteht am Ziel zuerst im Ordner `.fotoabgleich/teile`. Die App liest sie zurück, vergleicht die SHA-256 und gibt ihr erst dann den endgültigen Namen.
- Ersetzt wird nur, was die App schon einmal abgeglichen hat. Die bisherige Fassung bleibt auf derselben Seite in `.fotoabgleich/ersetzte-fassungen`.
- Die Schnittstellen zum Handy und zum NAS können nur löschen, was im Ordner `.fotoabgleich` liegt (eigene Teildateien und der Papierkorb), und leere Ordner. Eine Datei des Nutzers können sie nur umbenennen oder verschieben. Geht ein Ordnerpaar nur vom Handy zum NAS, bekommt der Abgleich für das Handy gar keinen Schreibzugriff.
- Was auf dem Handy gelöscht wurde, bleibt ohne den Schalter „Löschungen übertragen“ auf dem NAS und kommt nicht von selbst zurück.
- Wird ein Foto auf dem NAS verschoben oder umbenannt, zieht es auf dem Handy mit um, wenn das Ordnerpaar etwas aufs Handy überträgt. Die App erkennt es an der SHA-256 des Inhalts. Liegt am neuen Platz auf dem Handy schon eine andere Datei, oder wurde das Foto auf dem Handy geändert, bleibt es dort, wo es ist.
- Mit dem Schalter kommt Gelöschtes auf der anderen Seite in `.fotoabgleich/papierkorb` und lässt sich dort 30 Tage zurückholen. Es zählt nur, was nach dem Einschalten gelöscht wurde und auf der anderen Seite unverändert ist. Liegt ein Foto auf dem Handy noch an einer Stelle, die nicht übertragen wird, bleibt es auf dem NAS. Ist eine Seite nicht vollständig lesbar, wird nichts gelöscht. Bei mehr als 25 Dateien oder 10 % am Tag (bei kleinen Ordnerpaaren mehr als 4 Dateien), oder wenn auf einer Seite gar nichts mehr da ist, fragt die App erst.
- Wurde ein Foto seit dem letzten Abgleich auf beiden Seiten geändert, bleiben beide Fassungen erhalten. Welche den Namen behält, legt das Ordnerpaar fest.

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
| `BILDER_ORDNER` | Dorthin schreiben `OberflaecheTest` und `LoeschenTest` Bilder aller Ansichten |
| `APP_KEYSTORE`, `APP_KEYSTORE_PASSWORT` | Signaturschlüssel der App, Alias `fotoabgleich`. Er liegt außerhalb des Repositorys |

## Oberfläche
Farben, Schrift, Symbole und die Strecke zwischen Handy und NAS stehen in `app/src/main/kotlin/de/fotoabgleich/app/ui/Aussehen.kt`. Jeder Ordner behält eine eigene Farbe, die Nummern dafür merkt sich `Ablage.farbnummern`. Die Schrift Schibsted Grotesk liegt samt ihrer Lizenz (SIL Open Font License 1.1) in `app/src/main/res`.

Jede ausgelieferte Version braucht einen höheren `versionCode` in `app/build.gradle.kts` und denselben Schlüssel, sonst lehnt Android das Update ab.
