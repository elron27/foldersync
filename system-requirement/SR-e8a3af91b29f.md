---
id: e1d8d805-4832-4828-849a-e8a3af91b29f
type: system-requirement
status: draft
title: Bei vollem Ziel anhalten
requirement-type: functional
acceptance-criteria:
  - key: v73w
    text: Gegeben ein Ziel, dessen Speicher während der Übertragung voll wird, wenn der Abgleich anhält, dann ist die eigene Teildatei entfernt, jede andere Datei am Ziel unverändert und das Sync-Protokoll nennt den fehlenden Speicherplatz.
  - key: fdfk
    text: Gegeben ein wegen vollem Ziel angehaltener Abgleich, wenn wieder Platz ist und der nächste Abgleich endet, dann sind die fehlenden Dateien übertragen.
packages:
  - { id: 5bc145d5-7591-4a6f-940d-e60fd3d62762, version: n2:307f936bbe60b508, title: "Stufe 1: Handy zum NAS" }
verification-method: test
refines:
  - { id: 334de7ad-e8c1-4609-85d0-03df1983063f, version: n2:53a866743e8966f9, title: Fotos zwischen Handy und NAS synchronisieren }
---

Die App muss den Abgleich anhalten und einen Fehler melden, wenn am Ziel der Speicherplatz nicht reicht.
