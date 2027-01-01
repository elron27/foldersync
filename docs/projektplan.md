# Projektplan

Zentrale Aufgabenliste. Die Einzelheiten stehen in den Anforderungen (ReqSeq). Erledigtes wird im selben PR abgehakt.

## 0 Messversuch
- [x] Test-App bauen und gegen einen Ersatzserver prüfen ([messapp](../messapp/README.md)). Neue Umgebungsvariablen: `MESSAPP_KEYSTORE`, `MESSAPP_KEYSTORE_PASSWORT`, `SMB_PORT`, `SMB_PORT_SIGNIERT`, `SMB_DATEN`
- [ ] Eingabe des Besitzers: Testordner und eigenes NAS-Konto ohne Administratorrechte anlegen, Handy am PC anschließen ([Thread](https://claude.ai/code/project/chan_01LpmUNpbWdGgLmgyg6v21Ww?thread=cmsg_01LpmUNpbWdGgLmgyg6v21WwNq3zNuhSNQzugaFSXJNyQs))
- [ ] Übertragungsgeschwindigkeit am Gerät messen, getrennt für viele Fotos und große Videos, auch im Vergleich mit FolderSync, und Zielwerte in MB/s festlegen (SR-25fdaf)
- [ ] Dauer der vollständigen Prüfung bei 20.000 Dateien messen (SR-48495c)
- [ ] Gesamtdauer eines alltäglichen Abgleichs abschätzen und die vorgeschlagenen Werte bestätigen oder anpassen (SR-ccff15)
- [ ] Zeitaufwand für das Zurücklesen der Kopien messen (SR-a14f47)
- [ ] Ein Foto mit Standort hat auf dem NAS dieselbe SHA-256 wie die per USB geholte Datei (SR-4ae884)
- [ ] Nur falls SMB die Ziele verfehlt: dieselben Messungen mit SFTP

## 1 Handy zum NAS
- [ ] Alle Anforderungen aus dem Paket PKG-d62762 umsetzen und testen

## 2 Beide Richtungen
- [ ] Alle Anforderungen aus dem Paket PKG-cdece3 umsetzen und testen (Entscheidung D-95218c)
