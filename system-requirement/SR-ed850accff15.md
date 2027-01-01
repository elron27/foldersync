---
id: 203058bc-2261-4ee1-9876-ed850accff15
type: system-requirement
status: draft
title: Alltäglichen Abgleich in kurzer Gesamtdauer beenden
requirement-type: performance
acceptance-criteria:
  - key: bywy
    text: Gegeben ein abgeglichenes Ordnerpaar mit 20.000 Dateien, 11 neue Fotos mit zusammen höchstens 60 MB auf dem Handy und ein Handy im Heim-WLAN, wenn ein Abgleich mit vollständiger Prüfung gestartet wird, dann endet er nach höchstens 60 Sekunden und die 11 Fotos liegen bytegleich auf dem NAS.
  - key: c0zf
    text: Gegeben ein abgeglichenes Ordnerpaar mit 20.000 Dateien, 11 neue Fotos mit zusammen höchstens 60 MB auf dem Handy und ein Handy im Heim-WLAN, wenn ein automatischer Abgleich ohne vollständige Prüfung startet, dann endet er nach höchstens 60 Sekunden und die 11 Fotos liegen bytegleich auf dem NAS.
packages:
  - { id: 5bc145d5-7591-4a6f-940d-e60fd3d62762, version: n2:307f936bbe60b508, title: "Stufe 1: Handy zum NAS" }
verification-method: test
refines:
  - { id: 0bc6c5ff-9a10-476d-b0db-a5dc023cc684, version: n2:f64c9df7fd62a727, title: Schneller Abgleich }
---

Die App muss einen alltäglichen Abgleich mit 20.000 vorhandenen und 11 neuen Fotos im Heim-WLAN in höchstens 60 Sekunden beenden, mit und ohne vollständige Prüfung aller Dateien.

Gemessen wird vom Start bis zum Ende des Abgleichs, einschließlich der Prüfung der übertragenen Kopien. Der Wert ist ein Vorschlag aus dem Messversuch vom 01.01.2027: Mit vollständiger Prüfung dauerte ein solcher Lauf neben dem Router 5,3 bis 6,4 Sekunden und über einen WLAN-Repeater 18 bis 22 Sekunden. Den automatischen Lauf ohne vollständige Prüfung hat der Messversuch nicht gemessen. Zum Vergleich: Ein ähnlicher Lauf der bisher genutzten App dauerte 283 Minuten.
