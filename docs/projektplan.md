# Projektplan

Zentrale Aufgabenliste. Die Einzelheiten stehen in den Anforderungen (ReqSeq). Erledigtes wird im selben PR abgehakt.

## 0 Messversuch
- [x] Test-App bauen und gegen einen Ersatzserver prüfen ([messapp](../messapp/README.md)). Neue Umgebungsvariablen: `MESSAPP_KEYSTORE`, `MESSAPP_KEYSTORE_PASSWORT`, `SMB_PORT`, `SMB_PORT_SIGNIERT`, `SMB_DATEN`
- [x] Eingabe des Besitzers: Testordner und eigenes NAS-Konto ohne Administratorrechte anlegen, Handy am PC anschließen ([Thread](https://claude.ai/code/project/chan_01LpmUNpbWdGgLmgyg6v21Ww?thread=cmsg_01LpmUNpbWdGgLmgyg6v21WwNq3zNuhSNQzugaFSXJNyQs))
- [x] Übertragungsgeschwindigkeit am Gerät messen, getrennt für viele Fotos und große Videos (SR-25fdaf, [Messwerte](messwerte.md))
- [ ] Eingabe des Besitzers: dieselben Testdateien mit FolderSync übertragen, am selben Platz ([Thread](https://claude.ai/code/project/chan_01LpmUNpbWdGgLmgyg6v21Ww?thread=cmsg_01LpmUNpbWdGgLmgyg6v21WwNq3zNuhSNQzugaFSXJNyQs))
- [ ] Zielwerte in MB/s festlegen (SR-25fdaf)
- [x] Dauer der vollständigen Prüfung bei 20.000 Dateien messen: 3 bis 5 Sekunden, Ziel 5 Minuten (SR-48495c)
- [x] Gesamtdauer eines alltäglichen Abgleichs messen: 5 bis 22 Sekunden je nach WLAN, Ziel 6 Minuten (SR-ccff15)
- [ ] Vorgeschlagene Zielwerte bestätigen oder anpassen (SR-48495c, SR-ccff15)
- [x] Zeitaufwand für das Zurücklesen der Kopien messen: Upload etwa halb so schnell (SR-a14f47)
- [x] Ein Foto mit Standort hat auf dem NAS dieselbe SHA-256 wie die per USB geholte Datei (SR-4ae884)
- [x] SFTP ist nicht nötig, weil SMB die Zeitziele erreicht. Offen bleibt der Vergleich mit FolderSync

## 1 Handy zum NAS
- [ ] Alle Anforderungen aus dem Paket PKG-d62762 umsetzen und testen

## 2 Beide Richtungen
- [ ] Alle Anforderungen aus dem Paket PKG-cdece3 umsetzen und testen (Entscheidung D-95218c)
