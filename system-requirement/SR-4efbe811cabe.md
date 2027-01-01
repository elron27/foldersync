---
id: 163e7ffe-1910-484c-a975-4efbe811cabe
type: system-requirement
status: draft
title: Zugangsdaten verschlüsselt speichern
requirement-type: quality
acceptance-criteria:
  - key: ht1y
    text: Gegeben ein gespeichertes Konto mit einem eindeutigen Test-Passwort, wenn alle Dateien der App durchsucht werden, dann kommt das Passwort darin nicht im Klartext vor.
  - key: qgrc
    text: Gegeben ein gespeichertes Konto mit einem eindeutigen Test-Passwort, wenn Sync-Protokoll, Android-Systemprotokoll, Export und Android-Sicherung der App durchsucht werden, dann kommt das Passwort darin nicht vor, auch nicht verschlüsselt.
packages:
  - { id: 5bc145d5-7591-4a6f-940d-e60fd3d62762, version: n2:307f936bbe60b508, title: "Stufe 1: Handy zum NAS" }
verification-method: test
refines:
  - { id: 334de7ad-e8c1-4609-85d0-03df1983063f, version: n2:53a866743e8966f9, title: Fotos zwischen Handy und NAS synchronisieren }
---

Die App muss Zugangsdaten verschlüsselt speichern, mit einem Schlüssel aus dem Android Keystore. Außerhalb dieses Speichers, etwa in Sync-Protokoll, Export oder Sicherung, dürfen sie nicht vorkommen.
