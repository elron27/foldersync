# Projektplan

Zentrale Aufgabenliste. Die Einzelheiten stehen in den Anforderungen (ReqSeq). Erledigtes wird im selben PR abgehakt.

## 0 Messversuch
- [x] Test-App bauen und gegen einen Ersatzserver prüfen ([messapp](../messapp/README.md)). Neue Umgebungsvariablen: `MESSAPP_KEYSTORE`, `MESSAPP_KEYSTORE_PASSWORT`, `SMB_PORT`, `SMB_PORT_SIGNIERT`, `SMB_DATEN`
- [x] Eingabe des Besitzers: Testordner und eigenes NAS-Konto ohne Administratorrechte anlegen, Handy am PC anschließen ([Thread](https://claude.ai/code/project/chan_01LpmUNpbWdGgLmgyg6v21Ww?thread=cmsg_01LpmUNpbWdGgLmgyg6v21WwNq3zNuhSNQzugaFSXJNyQs))
- [x] Übertragungsgeschwindigkeit am Gerät messen, getrennt für viele Fotos und große Videos (SR-25fdaf, [Messwerte](messwerte.md))
- [x] Vergleich mit FolderSync entfällt: Der Besitzer hat am 1.1.2027 entschieden, direkt die App zu bauen
- [x] Zielwerte in MB/s vorschlagen: 25 MB/s mit Prüfung der Kopie, 40 MB/s für große Videos ohne Prüfung (SR-25fdaf, Draft)
- [x] Dauer der vollständigen Prüfung bei 20.000 Dateien messen: 3 bis 5 Sekunden, Ziel 30 Sekunden (SR-48495c)
- [x] Gesamtdauer eines alltäglichen Abgleichs messen: 5 bis 22 Sekunden je nach WLAN, Ziel 60 Sekunden (SR-ccff15)
- [x] Vorgeschlagene Zielwerte an die Messung anpassen (SR-48495c, SR-ccff15, Draft)
- [x] Zeitaufwand für das Zurücklesen der Kopien messen: Upload etwa halb so schnell (SR-a14f47)
- [x] Ein Foto mit Standort hat auf dem NAS dieselbe SHA-256 wie die per USB geholte Datei (SR-4ae884)
- [x] SFTP ist nicht nötig, weil SMB die Zeitziele erreicht

## 1 Handy zum NAS
Verbindung und Einstellungen: siehe [Messwerte und Empfehlung](messwerte.md) und Entscheidung D-6d32d1 (Draft).

- [x] Vier Entwürfe für die Oberfläche zeichnen, je vier Ansichten, hell und dunkel
- [x] Besitzer hat die Mischung aus A (Klartext) und C (Strecke) gewählt: [Projekt-Thread](https://claude.ai/code/project/chan_01LpmUNpbWdGgLmgyg6v21Ww?thread=cmsg_01LpmUNpbWdGgLmgyg6v21Ww4Gc57iJW5cxEWeaiAhVn4n), [Entwürfe](https://claude.ai/artifact/AcdY5YQsxQNvpFiehcuAHA)
- [ ] Gewählten Entwurf in der App umsetzen: Startseite mit Ordnerzeilen und Richtungspfeilen, laufender Abgleich, Verlauf, Einrichten, Warnung, je hell und dunkel
- [ ] Alle Anforderungen aus dem Paket PKG-d62762 umsetzen und testen

## 2 Beide Richtungen
- [ ] Alle Anforderungen aus dem Paket PKG-cdece3 umsetzen und testen (Entscheidung D-95218c)
