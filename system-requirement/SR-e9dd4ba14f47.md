---
id: 7d7152e8-d5fa-4d30-8548-e9dd4ba14f47
type: system-requirement
status: draft
title: Übertragene Dateien durch Zurücklesen prüfen
requirement-type: quality
acceptance-criteria:
  - key: pt66
    text: Gegeben eine Übertragung, bei der am Ziel ein Byte verändert ankommt, wenn die App die Datei prüft, dann gilt sie als fehlgeschlagen, erscheint nicht unter ihrem endgültigen Namen und steht mit Grund im Sync-Protokoll.
  - key: ynyb
    text: Gegeben eine für große Videos abgeschaltete Prüfung, wenn ein großes Video und ein Foto übertragen werden, dann liest die App nur das Foto zurück.
packages:
  - { id: 5bc145d5-7591-4a6f-940d-e60fd3d62762, version: n2:307f936bbe60b508, title: "Stufe 1: Handy zum NAS" }
verification-method: test
refines:
  - { id: 334de7ad-e8c1-4609-85d0-03df1983063f, version: n2:53a866743e8966f9, title: Fotos zwischen Handy und NAS synchronisieren }
---

Die App muss jede übertragene Datei vom Ziel zurücklesen und ihren SHA-256-Wert mit dem der Quelldatei vergleichen, bevor sie die Datei als übertragen bestätigt. Für große Videos kann der Nutzer diese Prüfung abschalten.

Offen: ab welcher Größe ein Video als groß gilt.
