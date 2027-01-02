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
- [x] Anforderungen aus dem Paket PKG-d62762 umsetzen und ohne Handy testen ([README](../README.md)). Neue Umgebungsvariablen: `APP_KEYSTORE`, `APP_KEYSTORE_PASSWORT`, `SMB_WLAN_PORT`, `BILDER_ORDNER`
- [x] Den gewählten Entwurf einbauen: Farbfeld mit Zustand, eine Strecke je Ordner, Verlauf mit den angekommenen Fotos, Ordnerpaar als Satz
- [x] Seiten lebendiger gestalten: Farbfeld auf jeder Seite, Zeilen auf gemeinsamen Flächen, jeder Ordner mit eigener fester Farbe
- [x] Testnachweise zu Stufe 1 in ReqSeq eintragen ([evidence](../evidence/stufe1-dae976e)), ohne die Messungen am Handy
- [x] Besitzer gibt die Bildschirmfotos der neuen Oberfläche frei (2.1.2027) ([Thread](https://claude.ai/code/project/chan_01LpmUNpbWdGgLmgyg6v21Ww?thread=cmsg_01LpmUNpbWdGgLmgyg6v21WwScCnYdwB8yfckqWrYm2swn))
- [x] Eingabe des Besitzers: App am Handy installieren, Rechte erteilen, NAS-Passwort eintippen ([Thread](https://claude.ai/code/project/chan_01LpmUNpbWdGgLmgyg6v21Ww?thread=cmsg_01LpmUNpbWdGgLmgyg6v21WwScCnYdwB8yfckqWrYm2swn))
- [x] Am Handy gemessen mit Version 1.1, 20.000 kleine Testdateien: Prüfung ohne Änderung 1 bis 2 Sekunden (SR-48495c, Ziel 30), mit 11 neuen Bildern und vollständiger Prüfung 12 Sekunden (SR-ccff15, Ziel 60)
- [x] Startseite zeigte nach einem Abgleich kurz die Zahl von vorher, am Handy gefunden und behoben
- [x] Geschwindigkeit je dreimal neben dem Router gemessen, Version 1.1, Median laut App: Fotos mit Prüfung 24,8 MB/s (Ziel 25 knapp verfehlt), Videos mit Prüfung 32,0, Videos ohne Prüfung 61,7 (SR-25fdaf). Die App rechnet ohne die rund eine Sekunde Vorbereitung, über die ganze Dauer ist es etwas weniger
- [x] Fotos schneller übertragen: Die App liest die Kopie schon zurück, während das NAS sie noch auf die Platte schreibt. Im nachgebauten WLAN rund 9 % schneller
- [x] Androids Hilfsdatei `.nomedia` nicht mehr übertragen, am Handy gefunden
- [x] Version 1.3 am Handy über 1.1 installiert: Konto, alle Ordnerpaare und der Verlauf sind noch da
- [x] Geschwindigkeit der Fotos mit Version 1.3 neben dem Router: zum NAS mit Prüfung Median 26,8 MB/s laut App, über die ganze Dauer rund 26,7 (Ziel 25 erreicht, SR-25fdaf/AK-s4pm)
- [x] Am echten NAS geprüft: 303 Testdateien und ein Testvideo mit Standort haben dieselbe SHA-256 wie auf dem Handy (per USB gebildet), der Standort ist erhalten (SR-4ae884)
- [ ] Am Handy messen: automatischer Abgleich ohne vollständige Prüfung (SR-ccff15), Netzwerkverkehr (SR-21f558, SR-3a848a), Update mit Dialog (SR-3a848a, SR-737244)
- [ ] 7 Tage ohne Öffnen der App am Honor-Handy, mit der Einstellung App-Start (SR-dd047d)
- [x] Besitzer hat entschieden (2.1.2027): kein stündlicher Abgleich nötig, von Hand und beim Anstecken zum Laden reicht. Einstellung „Beim Laden“ gebaut und ohne Handy getestet, bei neuen Ordnerpaaren vorgewählt (SR-3c70f8, SR-fe69c3) ([Thread](https://claude.ai/code/project/chan_01LpmUNpbWdGgLmgyg6v21Ww?thread=cmsg_01LpmUNpbWdGgLmgyg6v21WwEXUmFH6JK7vAQrNjDpyJfM))
- [x] Besitzer hat die Bilder der Einstellung „Beim Laden“ freigegeben (2.1.2027), Testnachweise eingetragen ([evidence](../evidence/laden-1bdf9a1)) ([Thread](https://claude.ai/code/project/chan_01LpmUNpbWdGgLmgyg6v21Ww?thread=cmsg_01LpmUNpbWdGgLmgyg6v21WwEXUmFH6JK7vAQrNjDpyJfM))
- [x] Am Handy mit Version 1.6, nur mit Testbildern und am USB-Kabel als Ladegerät: Nach dem Umstellen auf „Beim Laden“ und Verlassen der App begann der Abgleich sofort (11 Bilder), beim nächsten 15-Minuten-Takt kam kein zweiter (SR-3c70f8)
- [ ] Am Handy prüfen: Wie lange nach dem Anstecken beginnt der Abgleich, auch bei geschlossener App und wenn das WLAN später dazukommt (SR-3c70f8)
- [ ] Besitzer entscheidet: Belegt eine andere Datei auf dem NAS den Namen, meldet die App das bisher nur ([Thread](https://claude.ai/code/project/chan_01LpmUNpbWdGgLmgyg6v21Ww?thread=cmsg_01LpmUNpbWdGgLmgyg6v21WwScCnYdwB8yfckqWrYm2swn))
- [ ] Besitzer entscheidet: Ohne die Einstellung „Nur in bestimmten WLANs“ meldet sich der Zeitplan in jedem WLAN ohne Volumenbegrenzung an der gespeicherten NAS-Adresse an. In einem fremden WLAN könnte ein Angreifer diese Anmeldung mitschneiden. Vorschlag: das Heim-WLAN beim Einrichten abfragen ([Thread](https://claude.ai/code/project/chan_01LpmUNpbWdGgLmgyg6v21Ww?thread=cmsg_01LpmUNpbWdGgLmgyg6v21WwScCnYdwB8yfckqWrYm2swn))

## 2 Beide Richtungen
- [x] Oberfläche ergänzen: Auswahl der Richtung beim Einrichten, Pfeile in beide Richtungen auf der Strecke, Fotos vom NAS im Verlauf
- [x] Alle Anforderungen aus dem Paket PKG-cdece3 umsetzen und ohne Handy testen (Entscheidung D-95218c)
- [x] Besitzer gibt die Bildschirmfotos für beide Richtungen frei ([Thread](https://claude.ai/code/project/chan_01LpmUNpbWdGgLmgyg6v21Ww?thread=cmsg_01LpmUNpbWdGgLmgyg6v21WwNB8uictDhapjF3mSPgj9X4))
- [ ] Besitzer entscheidet: Ist ein Foto auf beiden Seiten geändert, behält die App ohne andere Einstellung beide Fassungen, die zweite heißt dann „Name (NAS).jpg“ oder „Name (Handy).jpg“ (SR-093c09) ([Thread](https://claude.ai/code/project/chan_01LpmUNpbWdGgLmgyg6v21Ww?thread=cmsg_01LpmUNpbWdGgLmgyg6v21WwNB8uictDhapjF3mSPgj9X4))
- [x] Besitzer hat entschieden (2.1.2027): Ein auf dem NAS verschobenes Foto zieht auf dem Handy mit um. Umgesetzt und ohne Handy getestet (SR-36c78f) ([evidence](../evidence/verschieben-2879621)) ([Thread](https://claude.ai/code/project/chan_01LpmUNpbWdGgLmgyg6v21Ww?thread=cmsg_01LpmUNpbWdGgLmgyg6v21WwNB8uictDhapjF3mSPgj9X4))
- [x] Am Handy mit Version 1.6 und Testbildern geprüft: auf dem NAS verschobene Fotos und ein umbenannter Ordner ziehen auf dem Handy mit um, ohne neue Übertragung und ohne Doppelte, auch in der Galerie. 8 verschobene Bilder danach bytegleich (SR-36c78f)
- [x] Am Handy mit Version 1.3 geprüft, nur mit Testbildern: zweimal 100 Bilder vom NAS geholt, alle 200 mit derselben SHA-256 wie das Original. Die 100 in einem Ordner ohne `.nomedia` stehen im Medienindex der Galerie. Ein danach auf dem Handy dazugelegtes Bild ging zum NAS
- [x] Geschwindigkeit vom NAS zum Handy neben dem Router, Version 1.3, drei Läufe zu je rund 100 Bildern: 36,9, 60,2 und 55,3 MB/s laut App. Am Arbeitsplatz waren es nur rund 4,5, dort bremst die Verbindung
- [x] Am Handy gefunden und behoben: „Neuer Ordner“ fehlte auf der obersten Ebene, lange Ordnernamen brachen mitten im Wort um, der Hinweis zum Akku klebte am Kopf
- [x] Besitzer hat die Bilder dieser drei Änderungen freigegeben (2.1.2027) ([Thread](https://claude.ai/code/project/chan_01LpmUNpbWdGgLmgyg6v21Ww?thread=cmsg_01LpmUNpbWdGgLmgyg6v21WwScCnYdwB8yfckqWrYm2swn))
- [x] Testnachweise zu Stufe 2 in ReqSeq eintragen ([evidence](../evidence/stufe2-cc3bbb5)), ohne die Messungen am Handy
- [ ] Ein unterbrochenes großes Video vom NAS dort fortsetzen, wo es abgebrochen ist. Bisher beginnt es von vorn

## 3 Löschungen auf Wunsch
- [x] Besitzer hat das Verhalten bestätigt (2.1.2027): Schalter je Ordnerpaar, ab Werk aus, Gelöschtes 30 Tage im Papierkorb, danach endgültig weg ([Thread](https://claude.ai/code/project/chan_01LpmUNpbWdGgLmgyg6v21Ww?thread=cmsg_01LpmUNpbWdGgLmgyg6v21WwFo2EPTxUPjCA47DgaB8Rk9))
- [x] Anforderungen aus dem Paket PKG-249315 umsetzen und ohne Handy testen (Entscheidung D-86880c)
- [x] Besitzer hat die Bildschirmfotos freigegeben (2.1.2027) und bestätigt, dass SR-598716, SR-eecc89 und SR-093c09 trotz der geänderten Entscheidung D-95218c unverändert gelten ([Thread](https://claude.ai/code/project/chan_01LpmUNpbWdGgLmgyg6v21Ww?thread=cmsg_01LpmUNpbWdGgLmgyg6v21WwFo2EPTxUPjCA47DgaB8Rk9))
- [x] Am Handy mit Version 1.5 und Testbildern geprüft: auf dem Handy gelöschte Fotos landen auf dem NAS im Papierkorb (SR-b47113), eines ließ sich zurückholen (SR-0d6791), vor dem Leeren eines Ordners fragt die App (SR-b2d43c). Auf dem NAS blieb kein leerer Ordner zurück
- [x] Am echten NAS geprüft: ein dort gelöschtes Foto kommt auf dem Handy in den Papierkorb
- [ ] Die 30-Tage-Frist des Papierkorbs am echten Gerät erleben
