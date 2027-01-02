---
id: 43e35c3e-0cf2-498d-b7e9-73eb7deecc89
type: system-requirement
status: draft
title: Neue und geänderte Dateien vom NAS aufs Handy übertragen
requirement-type: functional
acceptance-criteria:
  - key: dpx5
    text: Gegeben ein Ordnerpaar mit der Richtung „in beide Richtungen“ und ein neues Foto auf dem NAS, wenn der Abgleich endet, dann liegt es bytegleich im Ordner auf dem Handy.
  - key: pq99
    text: Gegeben ein Ordnerpaar mit der Richtung „vom NAS zum Handy“ und eine auf dem NAS geänderte, zuvor abgeglichene Datei, wenn der Abgleich endet, dann liegt die geänderte Fassung bytegleich auf dem Handy.
  - key: gjs3
    text: Gegeben ein abgeglichenes Foto, das auf dem Handy gelöscht wurde und auf dem NAS unverändert ist, wenn der Abgleich endet, dann liegt es nicht wieder auf dem Handy.
  - key: whs7
    text: Gegeben eine laufende Übertragung vom NAS aufs Handy, wenn der Prozess der App beendet wird, dann liegt auf dem Handy unter dem Namen der Datei keine unvollständige Datei, und eine dort zuvor vorhandene Fassung ist unverändert.
  - key: qwvz
    text: Gegeben eine Übertragung vom NAS, bei der auf dem Handy ein Byte verändert ankommt, wenn die App die Datei prüft, dann erscheint sie nicht unter ihrem endgültigen Namen und steht mit Grund im Sync-Protokoll.
  - key: rnsk
    text: Gegeben ein Handy, dessen freier Speicher für die nächste Datei nicht reicht, wenn der Abgleich diese Datei erreicht, dann hält er an, legt sie nicht an, lässt alle vorhandenen Dateien unverändert und das Sync-Protokoll nennt den fehlenden Speicherplatz.
  - key: zpzp
    text: Gegeben ein Foto auf dem NAS mit einem Änderungsdatum vor einem Jahr, wenn der Abgleich endet, dann weicht das Änderungsdatum auf dem Handy um höchstens 2 Sekunden davon ab.
  - key: ngj2
    text: Gegeben ein neues Foto und ein neues Video auf dem NAS, wenn der Abgleich endet, dann zeigt die Galerie des Handys beide ohne Neustart des Handys.
  - key: cfk1
    text: Gegeben ein Ordnerpaar mit der Richtung „in beide Richtungen“ und ein gerade vom NAS geholtes, unverändertes Foto, wenn der nächste Abgleich endet, dann hat er 0 Dateien übertragen und das Foto liegt auf dem NAS nur einmal.
packages:
  - { id: 324a679e-ff10-4689-aa25-0dd807cdece3, version: n2:c16d584c4ee4e437, title: "Stufe 2: Beide Richtungen" }
verification-method: test
refines:
  - { id: 334de7ad-e8c1-4609-85d0-03df1983063f, version: n2:53a866743e8966f9, title: Fotos zwischen Handy und NAS synchronisieren }
based-on:
  - { id: bce35dd8-987d-481c-a5d4-88832295218c, version: n2:4ec961560ec6541d, title: "Abgleich in beide Richtungen, in zwei Stufen" }
---

Die App muss bei einem Ordnerpaar mit der Richtung „vom NAS zum Handy“ oder „in beide Richtungen“ die neuen und die geänderten Dateien des NAS-Ordners auf das Handy übertragen. Ausgenommen sind Fotos, die auf dem Handy gelöscht wurden.

Auf dem Handy gelten dabei diese Schutzregeln:

- Die App schreibt jede Datei unter einem vorläufigen Namen, prüft sie und benennt sie erst dann um.
- Sie beginnt eine Datei nur, wenn der freie Speicher auf dem Handy dafür reicht.
- Sie erhält das Änderungsdatum mit einer Abweichung von höchstens 2 Sekunden. Der Wert ist ein Vorschlag, am Gerät zu bestätigen.
- Sie nimmt übertragene Fotos und Videos in die Galerie des Handys auf.
- Sie lädt vom NAS geholte Dateien nicht als neu wieder hoch.

Annahme von Claude, vom Besitzer nicht bestätigt: Auf dem Handy gelöschte Fotos sollen nicht zurückkommen.
