---
id: b7195fbb-5075-460d-b2ff-fdbafb3e1e06
type: system-requirement
status: draft
title: Android 14 bis Android 17 unterstützen
requirement-type: constraint
acceptance-criteria:
  - key: djsh
    text: Das Manifest des Release-Builds nennt API 37 als Zielversion und API 34 als Mindestversion.
packages:
  - { id: 5bc145d5-7591-4a6f-940d-e60fd3d62762, version: n2:307f936bbe60b508, title: "Stufe 1: Handy zum NAS" }
verification-method: inspection
refines:
  - { id: 334de7ad-e8c1-4609-85d0-03df1983063f, version: n2:53a866743e8966f9, title: Fotos zwischen Handy und NAS synchronisieren }
---

Die App muss für Android 17 (API 37) als Zielversion gebaut sein und ab Android 14 (API 34) als Mindestversion laufen.

Annahme von Claude, vom Besitzer nicht bestätigt: Die Mindestversion genügt, solange nur das Handy des Besitzers zählt.
