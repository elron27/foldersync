---
id: ee46fab8-260f-45d6-9871-1deec9e9f716
type: system-requirement
status: draft
title: Ohne volles Leserecht keinen Abgleich starten
requirement-type: functional
acceptance-criteria:
  - key: stdq
    text: Gegeben ein entzogenes Leserecht, wenn ein Abgleich beginnen soll, dann überträgt die App nichts und zeigt den Hinweis.
  - key: hctp
    text: Gegeben ein auf ausgewählte Fotos eingeschränktes Leserecht, wenn ein Abgleich beginnen soll, dann überträgt die App nichts und zeigt den Hinweis.
  - key: m87b
    text: Gegeben der angezeigte Hinweis, wenn der Nutzer ihn antippt, dann öffnet sich die Android-Einstellung, in der er das Recht erteilen kann.
packages:
  - { id: 5bc145d5-7591-4a6f-940d-e60fd3d62762, version: n2:307f936bbe60b508, title: "Stufe 1: Handy zum NAS" }
verification-method: test
refines:
  - { id: 334de7ad-e8c1-4609-85d0-03df1983063f, version: n2:53a866743e8966f9, title: Fotos zwischen Handy und NAS synchronisieren }
---

Die App darf keinen Abgleich starten, solange das Leserecht für den Handy-Ordner fehlt oder auf einzelne Dateien eingeschränkt ist. Sie zeigt dann einen Hinweis, der zur passenden Android-Einstellung führt.
