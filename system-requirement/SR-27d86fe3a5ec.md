---
id: 777859de-a3aa-47b2-9a29-27d86fe3a5ec
type: system-requirement
status: draft
title: Ersetzte Fassungen auf dem NAS aufbewahren
requirement-type: functional
acceptance-criteria:
  - key: ms5r
    text: Gegeben ein abgeglichenes Foto, das auf dem Handy geändert wurde, wenn der Abgleich die Fassung auf dem NAS ersetzt hat, dann liegt die vorherige Fassung bytegleich im Aufbewahrungsordner.
  - key: z2fb
    text: Gegeben eine vor 29 Tagen ersetzte Fassung, wenn ein Abgleich endet, dann ist sie im Aufbewahrungsordner vorhanden.
packages:
  - { id: 5bc145d5-7591-4a6f-940d-e60fd3d62762, version: n2:307f936bbe60b508, title: "Stufe 1: Handy zum NAS" }
verification-method: test
refines:
  - { id: 334de7ad-e8c1-4609-85d0-03df1983063f, version: n2:53a866743e8966f9, title: Fotos zwischen Handy und NAS synchronisieren }
---

Die App muss jede Fassung einer Datei, die sie auf dem NAS ersetzt, mindestens 30 Tage auf dem NAS aufbewahren.

Die 30 Tage sind ein Vorschlag, vom Besitzer zu bestätigen. Offen: ob und wie ältere Fassungen danach entfernt werden. Solange das offen ist, entfernt die App sie nicht von selbst, weil sie keine Fotos des Nutzers löschen soll.
