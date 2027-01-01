# Messwerte vom echten Gerät

Gemessen mit der [Test-App](../messapp/README.md) auf einem Android-17-Handy gegen ein Heim-NAS mit zwei Laufwerksschächten und 1-Gbit-Anschluss, über SMB. Nur Kopien in einem Testordner: etwa 80 Fotos (420 MB), 7 Videos (1.070 MB) und 20.000 kleine Platzhalterdateien.

## Übertragung direkt neben dem Router, in MB/s

Mehrere Werte sind mehrere Runden. Die dritte Runde ist unvollständig, Fehler gab es keine.

| Einstellung | Fotos zum NAS | Fotos zum Handy | Videos zum NAS | Videos zum Handy |
|---|---|---|---|---|
| smbj ohne Anpassung | 16,6 | 17,4 | 18,5 (Zeitgrenze erreicht) | 19,4 |
| Hardware-Signatur, ein Block | 26,7 | 26,5 | 29,1 | 31,9 |
| **Empfohlen** | 65,2 / 45,1 / 66,1 | 70,6 / 62,2 / 70,1 | 64,5 / 58,1 | 72,8 / 48,5 |
| Empfohlen, mit Prüfung der Kopie | 29,6 / 29,1 / 26,9 | 44,8 / 64,4 | 34,2 / 30,7 | 62,0 / 42,6 |
| Empfohlen, ohne Signatur | 64,3 | 66,9 | 63,1 | 71,0 |
| Empfohlen, SMB 3 | 58,2 | 69,3 | 62,0 | 67,8 |

Lange nicht gelesene Dateien kamen mit 59 bis 71 MB/s vom NAS, die Downloads stammen also nicht nur aus dessen Arbeitsspeicher.

Zielwerte neben dem Router (SR-25fdaf): 25 MB/s zum NAS mit Prüfung der Kopie, 40 MB/s für große Videos ohne Prüfung. Beide sind in dieser Messung erreicht.

## Abgleich

| Messung | Ergebnis | Zielwert |
|---|---|---|
| 20.000 Dateien vollständig prüfen (SR-48495c) | 3,1 bis 4,8 s | 30 Sekunden |
| Prüfen und 11 neue Fotos samt Zurücklesen (SR-ccff15) | 5,3 bis 6,4 s | 60 Sekunden |
| Dasselbe über einen WLAN-Repeater | 18 bis 22 s | 60 Sekunden |
| Foto mit Standort bytegleich (SR-4ae884) | ein Foto geprüft, SHA-256 gleich | gleich |

Über einen WLAN-Repeater lagen alle Einstellungen außer der langsamen Java-Signatur zwischen 7 und 13 MB/s. Dort begrenzt das Funknetz, nicht die App.

## Empfehlung für die App

- SMB behalten, SFTP ist nicht nötig. SMB 3 kostet kaum Tempo.
- Signatur eingeschaltet lassen, aber über die Plattform-Kryptografie rechnen.
- Blöcke von 1 MB. Fotos: 4 Verbindungen mit je 4 Blöcken voraus. Videos: 1 Verbindung mit 8 Blöcken voraus. 8 Verbindungen brachten bei Fotos nur wenig mehr.
- Kopien von Fotos standardmäßig zurücklesen. Das halbiert etwa das Tempo zum NAS.
- smbj nicht unverändert einsetzen: Es signiert in reinem Java und schickt nur einen Block auf einmal. Als Vorlage dienen im Messkern (`messapp/core/src/main/kotlin/`) `SchnelleSicherheit.kt`, `SmbVerbindung.kt` und `Uebertragung.kt`.

## Grenzen der Messung

- Ein Handy, ein NAS, ein Abend, meist ein bis drei Runden je Einstellung.
- Ein Vergleich mit FolderSync wurde nicht gemessen. Der Besitzer hat entschieden, direkt die App zu bauen.
