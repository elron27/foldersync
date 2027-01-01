---
id: 97a1e17d-511c-403a-89b5-4f0d24fbd91d
type: system-requirement
status: draft
title: Stand der Sicherung anzeigen
requirement-type: functional
acceptance-criteria:
  - key: gb7t
    text: Gegeben ein vollständig abgeglichenes Ordnerpaar und drei danach aufgenommene Fotos, wenn der Nutzer die App öffnet, dann zeigt sie den Zeitpunkt des letzten vollständigen Abgleichs und drei nicht übertragene Dateien.
  - key: qk4j
    text: Gegeben ein Abgleich, der mit Fehlern endete, wenn der Nutzer die App öffnet, dann ist der Zeitpunkt des letzten vollständigen Abgleichs unverändert.
packages:
  - { id: 5bc145d5-7591-4a6f-940d-e60fd3d62762, version: n2:307f936bbe60b508, title: "Stufe 1: Handy zum NAS" }
verification-method: test
refines:
  - { id: 334de7ad-e8c1-4609-85d0-03df1983063f, version: n2:53a866743e8966f9, title: Fotos zwischen Handy und NAS synchronisieren }
---

Die App muss für jedes Ordnerpaar den Zeitpunkt des letzten vollständigen Abgleichs und die Zahl der noch nicht übertragenen Dateien anzeigen.
