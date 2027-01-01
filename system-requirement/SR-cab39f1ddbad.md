---
id: 37e4b00e-d23d-4806-bc94-cab39f1ddbad
type: system-requirement
status: draft
title: Abgebrochenen Abgleich fortsetzen
requirement-type: functional
acceptance-criteria:
  - key: ms1r
    text: Gegeben ein Abgleich mit zehn neuen Dateien, der nach der dritten vollständig übertragenen Datei abgebrochen wurde, wenn der nächste Abgleich endet, dann liegen genau diese zehn Dateien bytegleich und ohne Dubletten am Ziel.
  - key: hf5j
    text: Gegeben ein Abgleich mit zehn neuen Dateien, der nach der dritten vollständig übertragenen Datei abgebrochen wurde, wenn der nächste Abgleich läuft, dann werden die drei bereits vollständig übertragenen Dateien nicht erneut übertragen.
  - key: gtz7
    text: Gegeben ein erster Abgleich mit 20.000 Dateien, der mindestens dreimal unterbrochen wird, wenn die folgenden Abgleiche laufen, dann liegen am Ende alle 20.000 Dateien bytegleich und ohne Dubletten am Ziel.
verification-method: test
refines:
  - { id: 334de7ad-e8c1-4609-85d0-03df1983063f, version: n2:53a866743e8966f9, title: Fotos zwischen Handy und NAS synchronisieren }
packages:
  - { id: 5bc145d5-7591-4a6f-940d-e60fd3d62762, version: n2:307f936bbe60b508, title: "Stufe 1: Handy zum NAS" }
---

Die App muss nach einem abgebrochenen Abgleich beim nächsten Abgleich denselben Endstand herstellen wie ein ungestörter Abgleich.

Annahme von Claude, vom Besitzer nicht bestätigt: Android kann Hintergrundarbeit jederzeit abbrechen, deshalb muss die App mit einem Abbruch rechnen.
