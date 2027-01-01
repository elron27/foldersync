---
id: 9d0e5ec5-7669-4ede-a9fb-f8bc52768cfc
type: system-requirement
status: draft
title: Dateien mit Inhalt nie durch leere Dateien ersetzen
requirement-type: functional
acceptance-criteria:
  - key: z7pd
    text: Gegeben ein abgeglichenes Foto, dessen Datei auf dem Handy auf 0 Byte geschrumpft ist, wenn der Abgleich endet, dann ist die Fassung auf dem NAS bytegleich wie zuvor und das Sync-Protokoll nennt die Datei als übersprungen.
packages:
  - { id: 5bc145d5-7591-4a6f-940d-e60fd3d62762, version: n2:307f936bbe60b508, title: "Stufe 1: Handy zum NAS" }
verification-method: test
refines:
  - { id: 334de7ad-e8c1-4609-85d0-03df1983063f, version: n2:53a866743e8966f9, title: Fotos zwischen Handy und NAS synchronisieren }
---

Die App darf eine Datei mit Inhalt nicht durch eine Datei mit 0 Byte ersetzen.
